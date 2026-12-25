package cn.edu.nuist.canteen.order;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import cn.edu.nuist.canteen.catalog.BusinessDay;
import cn.edu.nuist.canteen.order.Orders.Detail;
import cn.edu.nuist.canteen.order.Orders.Line;
import cn.edu.nuist.canteen.order.Orders.RequestedLine;
import cn.edu.nuist.canteen.order.Orders.Status;
import cn.edu.nuist.canteen.order.Orders.Submission;
import cn.edu.nuist.canteen.order.Orders.Summary;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class OrderService {

    private final OrderMapper orders;

    OrderService(OrderMapper orders) {
        this.orders = orders;
    }

    @Transactional
    public Detail submit(long dinerId, Submission request) {
        var items = request.items().stream().sorted(Comparator.comparing(RequestedLine::dishId)).toList();
        var dishIds = items.stream().map(RequestedLine::dishId).distinct().toList();
        if (dishIds.size() != items.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "同一道菜在一笔订单中只能出现一次");
        }

        // Serializes submissions by the same diner, including concurrent retries of a request ID.
        if (orders.lockDiner(dinerId) == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请重新登录");
        }
        String requestId = request.requestId().toString();
        var existing = orders.findByRequest(dinerId, requestId);
        if (existing != null) {
            return replay(existing, request, items);
        }

        var acceptingOrders = orders.lockStall(request.stallId());
        if (acceptingOrders == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "商家不存在");
        }
        if (!acceptingOrders) {
            throw conflict("商家已暂停接单");
        }
        var bizDate = BusinessDay.today();
        boolean limited = orders.hasLimitedStock(request.stallId(), dishIds, bizDate);
        var quotes = orders.lockAvailableDishes(request.stallId(), dishIds, bizDate, limited);
        if (quotes.size() != items.size()) {
            throw conflict("菜品库存或销售状态已变化，请重新查看菜单");
        }

        List<Line> lines = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            var quote = quotes.get(i);
            if (quote.stock() != null && item.quantity() > quote.stock()) {
                throw conflict(quote.dishName() + "仅剩 " + quote.stock() + " 份，请核对数量后重新提交");
            }
            if (quote.unitPrice().compareTo(item.expectedPrice()) != 0) {
                throw conflict("菜品价格已变化，请核对最新价格后重新提交");
            }
            lines.add(new Line(quote.dishId(), quote.dishName(), quote.unitPrice(), item.quantity(), quote.dailyStockId()));
        }

        BigDecimal total = lines.stream().map(Line::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        orders.insertOrder(dinerId, request.stallId(), requestId, total, request.paymentMethod());
        var created = orders.findByRequest(dinerId, requestId);
        orders.insertLines(created.id(), lines);
        // Stock was checked under FOR UPDATE. MySQL counts both tables in this joined update.
        if (limited) {
            orders.reserveStock(created.id());
        }
        orders.recordState(created.id(), dinerId, null, Status.PENDING, null);
        return detail(created);
    }

    List<Summary> dinerOrders(long dinerId) {
        return orders.findByDiner(dinerId);
    }

    List<Summary> stallOrders(long stallId) {
        return orders.findByStall(stallId);
    }

    Detail dinerOrder(long orderId, long dinerId) {
        return detail(orders.findDinerOrder(orderId, dinerId));
    }

    Detail stallOrder(long orderId, long stallId) {
        return detail(orders.findStallOrder(orderId, stallId));
    }

    @Transactional
    public Summary cancel(long orderId, long dinerId) {
        int changed = orders.cancel(orderId, dinerId);
        var order = orders.findDinerOrder(orderId, dinerId);
        return finishTransition(order, changed, dinerId, Status.PENDING);
    }

    @Transactional
    public Summary decide(long orderId, long actorId, long stallId, Status status, String reason) {
        int changed = orders.decide(orderId, stallId, status, reason);
        var order = orders.findStallOrder(orderId, stallId);
        return finishTransition(order, changed, actorId, Status.PENDING);
    }

    @Transactional
    public Summary markReady(long orderId, long actorId, long stallId) {
        var current = orders.lockStallOrder(orderId, stallId);
        if (current == null) {
            throw notFound();
        }
        if (current.status() != Status.PREPARING) {
            throw conflict("订单状态已变化，请刷新后查看");
        }
        for (int attempt = 0; attempt < 10; attempt++) {
            String pickupCode = randomPickupCode();
            try {
                int changed = orders.markReady(orderId, stallId, pickupCode);
                if (changed == 0) {
                    throw conflict("订单状态已变化，请刷新后查看");
                }
                orders.recordState(orderId, actorId, Status.PREPARING, Status.READY, null);
                return orders.findStallOrder(orderId, stallId);
            } catch (DuplicateKeyException duplicate) {
                // Another order in this stall currently holds this code, try another one.
            }
        }
        throw conflict("暂时无法生成取餐码，请重试");
    }

    @Transactional
    public Summary markNoShow(long orderId, long actorId, long stallId) {
        var current = orders.lockStallOrder(orderId, stallId);
        if (current == null) {
            throw notFound();
        }
        if (current.status() != Status.READY) {
            throw conflict("只有待取餐的订单可以标记未取餐");
        }
        int changed = orders.markNoShow(orderId, stallId);
        if (changed == 0) {
            throw conflict("订单状态已变化，请刷新后查看");
        }
        releaseStock(orderId);
        orders.recordState(orderId, actorId, Status.READY, Status.NO_SHOW, null);
        return orders.findStallOrder(orderId, stallId);
    }

    @Transactional
    public Summary voidOrder(long orderId, long actorId, long stallId, String reason) {
        var current = orders.lockStallOrder(orderId, stallId);
        if (current == null) {
            throw notFound();
        }
        if (current.status() != Status.PREPARING && current.status() != Status.READY) {
            throw conflict("只有备餐中或待取餐的订单可以作废");
        }
        int changed = orders.voidOrder(orderId, stallId, reason);
        if (changed == 0) {
            throw conflict("订单状态已变化，请刷新后查看");
        }
        releaseStock(orderId);
        orders.recordState(orderId, actorId, current.status(), Status.VOIDED, reason);
        return orders.findStallOrder(orderId, stallId);
    }

    Detail pickup(long stallId, String pickupCode) {
        var summary = orders.findPickup(stallId, pickupCode);
        if (summary == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到有效取餐码对应的订单");
        }
        return detail(summary);
    }

    @Transactional
    public Summary confirmPickup(long orderId, long stallId, long actorId, String pickupCode) {
        int changed = orders.complete(orderId, stallId, pickupCode);
        var order = orders.findStallOrder(orderId, stallId);
        if (order == null) {
            throw notFound();
        }
        if (changed == 0) {
            if (order.status() != Status.READY) {
                throw conflict("订单已不在待取餐状态，请重新核验");
            }
            throw conflict("取餐码与此订单不匹配，请重新核验");
        }
        orders.recordState(orderId, actorId, Status.READY, Status.COMPLETED, null);
        return order;
    }

    private Detail detail(Summary order) {
        if (order == null) {
            throw notFound();
        }
        return new Detail(order, orders.findLines(order.id()), orders.findStateEvents(order.id()));
    }

    private Summary finishTransition(Summary order, int changed, long actorId, Status previous) {
        if (order == null) {
            throw notFound();
        }
        if (changed == 0) {
            throw conflict("订单状态已变化，请刷新后查看");
        }
        if (order.status() == Status.CANCELLED || order.status() == Status.REJECTED) {
            releaseStock(order.id());
        }
        orders.recordState(order.id(), actorId, previous, order.status(), order.reason());
        return order;
    }

    private Detail replay(Summary existing, Submission request, List<RequestedLine> items) {
        var lines = orders.findLines(existing.id());
        if (existing.stallId() != request.stallId() || existing.paymentMethod() != request.paymentMethod()
                || lines.size() != items.size()) {
            throw conflict("此提交编号已用于另一笔订单");
        }
        for (int i = 0; i < lines.size(); i++) {
            var line = lines.get(i);
            var item = items.get(i);
            if (line.dishId() != item.dishId() || line.quantity() != item.quantity()
                    || line.unitPrice().compareTo(item.expectedPrice()) != 0) {
                throw conflict("此提交编号已用于另一笔订单");
            }
        }
        return detail(existing);
    }

    private void releaseStock(long orderId) {
        orders.releaseStock(orderId);
        orders.releaseLegacyStock(orderId);
    }

    private static String randomPickupCode() {
        return String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在");
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
