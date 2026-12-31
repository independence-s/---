package cn.edu.nuist.canteen.order;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import cn.edu.nuist.canteen.catalog.BusinessDay;
import cn.edu.nuist.canteen.order.Orders.Detail;
import cn.edu.nuist.canteen.order.Orders.Line;
import cn.edu.nuist.canteen.order.Orders.PickupConfirmation;
import cn.edu.nuist.canteen.order.Orders.RequestedLine;
import cn.edu.nuist.canteen.order.Orders.Status;
import cn.edu.nuist.canteen.order.Orders.Submission;
import cn.edu.nuist.canteen.order.Orders.Summary;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class OrderService {

    private final OrderMapper orders;
    private final ApplicationEventPublisher events;

    OrderService(OrderMapper orders, ApplicationEventPublisher events) {
        this.orders = orders;
        this.events = events;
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
        int pickupNumber = nextPickupNumber(request.stallId(), bizDate);
        orders.insertOrder(dinerId, request.stallId(), requestId, total, request.paymentMethod(), bizDate, pickupNumber);
        var created = orders.findByRequest(dinerId, requestId);
        orders.insertLines(created.id(), lines);
        // Stock was checked under FOR UPDATE. MySQL counts both tables in this joined update.
        if (limited) {
            orders.reserveStock(created.id());
        }
        orders.recordState(created.id(), dinerId, null, created.status(), null);
        events.publishEvent(new OrderChanged(dinerId, created.stallId()));
        events.publishEvent(new WaitingDinersChanged(created.stallId()));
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
        if (current.status() != Status.PREPARING && current.status() != Status.PENDING) {
            throw conflict("订单状态已变化，请刷新后查看");
        }
        LocalDate bizDate = current.pickupBizDate();
        Integer pickupNumber = current.pickupNumber();
        // Orders placed before V16 get a number when they first enter READY.
        if (pickupNumber == null) {
            bizDate = BusinessDay.today();
            pickupNumber = nextPickupNumber(stallId, bizDate);
        }
        if (orders.markReady(orderId, stallId, bizDate, pickupNumber) == 0) {
            throw conflict("订单状态已变化，请刷新后查看");
        }
        recordTransition(orderId, stallId, actorId, current.status(), Status.READY, null);
        events.publishEvent(new WaitingDinersChanged(stallId));
        return orders.findStallOrder(orderId, stallId);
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
        recordTransition(orderId, stallId, actorId, Status.READY, Status.NO_SHOW, null);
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
        recordTransition(orderId, stallId, actorId, current.status(), Status.VOIDED, reason);
        if (current.status() == Status.PREPARING) {
            events.publishEvent(new WaitingDinersChanged(stallId));
        }
        return orders.findStallOrder(orderId, stallId);
    }

    Detail pickup(long stallId, String pickupCode) {
        var summary = orders.findPickup(stallId, pickupCode);
        if (summary == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到有效取餐码对应的订单");
        }
        return detail(summary);
    }

    Detail numberedPickup(long stallId, int pickupNumber) {
        var summary = orders.findNumberedPickup(stallId, BusinessDay.today(), pickupNumber);
        if (summary == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "今天没有这个号码的待取餐订单");
        }
        return detail(summary);
    }

    @Transactional
    public Summary confirmPickup(long orderId, long stallId, long actorId, PickupConfirmation request) {
        int changed = request.pickupCode() == null
                ? orders.completeNumbered(orderId, stallId, request.pickupBizDate(), request.pickupNumber())
                : orders.complete(orderId, stallId, request.pickupCode());
        var order = orders.findStallOrder(orderId, stallId);
        if (order == null) {
            throw notFound();
        }
        if (changed == 0) {
            if (order.status() != Status.READY) {
                throw conflict("订单已不在待取餐状态，请重新核验");
            }
            throw conflict("取餐信息与此订单不匹配，请重新核验");
        }
        recordTransition(orderId, stallId, actorId, Status.READY, Status.COMPLETED, null);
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
            events.publishEvent(new WaitingDinersChanged(order.stallId()));
        }
        recordTransition(order.id(), order.stallId(), actorId, previous, order.status(), order.reason());
        return order;
    }

    private void recordTransition(long orderId, long stallId, long actorId, Status previous, Status next, String reason) {
        orders.recordState(orderId, actorId, previous, next, reason);
        events.publishEvent(new OrderChanged(orders.findDinerId(orderId), stallId));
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

    private int nextPickupNumber(long stallId, LocalDate bizDate) {
        orders.incrementPickupNumber(stallId, bizDate);
        return orders.readPickupNumber(stallId, bizDate);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在");
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
