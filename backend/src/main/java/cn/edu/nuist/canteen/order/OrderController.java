package cn.edu.nuist.canteen.order;

import java.util.List;

import cn.edu.nuist.canteen.account.CanteenPrincipal;
import cn.edu.nuist.canteen.order.Orders.Detail;
import cn.edu.nuist.canteen.order.Orders.NoShow;
import cn.edu.nuist.canteen.order.Orders.PickupConfirmation;
import cn.edu.nuist.canteen.order.Orders.Rejection;
import cn.edu.nuist.canteen.order.Orders.Status;
import cn.edu.nuist.canteen.order.Orders.Submission;
import cn.edu.nuist.canteen.order.Orders.Summary;
import cn.edu.nuist.canteen.order.Orders.Voiding;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
class OrderController {

    private final OrderService orders;
    private final OrderStreams streams;

    OrderController(OrderService orders, OrderStreams streams) {
        this.orders = orders;
        this.streams = streams;
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    Detail submit(@AuthenticationPrincipal CanteenPrincipal principal, @Valid @RequestBody Submission request) {
        return orders.submit(principal.accountId(), request);
    }

    @GetMapping("/orders")
    List<Summary> dinerOrders(@AuthenticationPrincipal CanteenPrincipal principal) {
        return orders.dinerOrders(principal.accountId());
    }

    @GetMapping(value = {"/orders/events", "/staff/orders/events"}, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    ResponseEntity<SseEmitter> orderEvents(@AuthenticationPrincipal CanteenPrincipal principal, HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).header("X-Accel-Buffering", "no")
                .body(streams.connect(principal, request.getSession(false)));
    }

    @GetMapping("/orders/{id}")
    Detail dinerOrder(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long id) {
        return orders.dinerOrder(id, principal.accountId());
    }

    @PostMapping("/orders/{id}/cancel")
    Summary cancel(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long id) {
        return orders.cancel(id, principal.accountId());
    }

    @GetMapping("/staff/orders")
    List<Summary> stallOrders(@AuthenticationPrincipal CanteenPrincipal principal) {
        return orders.stallOrders(principal.stallId());
    }

    @GetMapping("/staff/orders/{id}")
    Detail stallOrder(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long id) {
        return orders.stallOrder(id, principal.stallId());
    }

    @PostMapping("/staff/orders/{id}/accept")
    Summary accept(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long id) {
        return orders.decide(id, principal.accountId(), principal.stallId(), Status.PREPARING, null);
    }

    @PostMapping("/staff/orders/{id}/reject")
    Summary reject(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long id,
            @Valid @RequestBody Rejection request) {
        return orders.decide(id, principal.accountId(), principal.stallId(), Status.REJECTED, request.reason().strip());
    }

    @PostMapping("/staff/orders/{id}/ready")
    Summary ready(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long id) {
        return orders.markReady(id, principal.accountId(), principal.stallId());
    }

    @PostMapping("/staff/orders/{id}/void")
    Summary voidOrder(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long id,
            @Valid @RequestBody Voiding request) {
        return orders.voidOrder(id, principal.accountId(), principal.stallId(), request.reason().strip());
    }

    @PostMapping("/staff/orders/{id}/no-show")
    Summary noShow(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long id,
            @Valid @RequestBody NoShow request) {
        return orders.markNoShow(id, principal.accountId(), principal.stallId());
    }

    @GetMapping("/staff/pickup-codes/{code}")
    Detail pickup(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable String code) {
        return orders.pickup(principal.stallId(), code.strip());
    }

    @GetMapping("/staff/pickup-numbers/{number}")
    Detail numberedPickup(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable @Positive int number) {
        return orders.numberedPickup(principal.stallId(), number);
    }

    @PostMapping("/staff/orders/{id}/confirm-pickup")
    Summary confirmPickup(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long id,
            @Valid @RequestBody PickupConfirmation request) {
        return orders.confirmPickup(id, principal.stallId(), principal.accountId(), request);
    }
}
