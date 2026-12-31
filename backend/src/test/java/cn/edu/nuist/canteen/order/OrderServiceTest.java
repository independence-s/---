package cn.edu.nuist.canteen.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import cn.edu.nuist.canteen.catalog.BusinessDay;
import cn.edu.nuist.canteen.order.Orders.DishQuote;
import cn.edu.nuist.canteen.order.Orders.PaymentMethod;
import cn.edu.nuist.canteen.order.Orders.PickupConfirmation;
import cn.edu.nuist.canteen.order.Orders.RequestedLine;
import cn.edu.nuist.canteen.order.Orders.Status;
import cn.edu.nuist.canteen.order.Orders.Submission;
import cn.edu.nuist.canteen.order.Orders.Summary;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class OrderServiceTest {

    private OrderMapper mapper;
    private OrderService service;
    private ApplicationEventPublisher events;

    @BeforeEach
    void setUp() {
        mapper = mock(OrderMapper.class);
        events = mock(ApplicationEventPublisher.class);
        service = new OrderService(mapper, events);
    }

    private static Summary summary(long id, Status status) {
        return summary(id, status, null, null);
    }

    private static Summary summary(long id, Status status, LocalDate pickupDate, Integer pickupNumber) {
        return new Summary(id, 10L, "家常快餐", "第一食堂", 1, status, new BigDecimal("20.00"), null, null, null,
                Instant.parse("2026-01-01T00:00:00Z"), PaymentMethod.ON_SITE, pickupDate, pickupNumber);
    }

    @Test
    void submitRejectsChangedPrice() {
        long dinerId = 1L;
        UUID requestId = UUID.randomUUID();
        when(mapper.lockDiner(dinerId)).thenReturn(dinerId);
        when(mapper.findByRequest(dinerId, requestId.toString())).thenReturn(null);
        when(mapper.lockStall(10L)).thenReturn(true);
        when(mapper.lockAvailableDishes(eq(10L), anyList(), eq(BusinessDay.today()), eq(false)))
                .thenReturn(List.of(new DishQuote(100L, "鸡腿饭", new BigDecimal("13.50"), null, 40L)));

        var request = new Submission(10L, requestId,
                List.of(new RequestedLine(100L, 1, new BigDecimal("12.00"))));

        var error = assertThrows(ResponseStatusException.class, () -> service.submit(dinerId, request));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertTrue(error.getReason().contains("价格"));
        verify(mapper, never()).insertOrder(anyLong(), anyLong(), anyString(), any(), any(), any(), anyInt());
    }

    @Test
    void submitStartsPreparingAndSnapshotsLines() {
        long dinerId = 1L;
        UUID requestId = UUID.randomUUID();
        var today = BusinessDay.today();
        var created = new Summary(7L, 10L, "家常快餐", "第一食堂", 1, Status.PREPARING, new BigDecimal("27.00"), null, null, null,
                Instant.parse("2026-01-01T00:00:00Z"), PaymentMethod.ON_SITE, today, 1);
        var line = new Orders.Line(100L, "鸡腿饭", new BigDecimal("13.50"), 2, 40L);

        when(mapper.lockDiner(dinerId)).thenReturn(dinerId);
        when(mapper.findByRequest(dinerId, requestId.toString())).thenReturn(null, created);
        when(mapper.lockStall(10L)).thenReturn(true);
        when(mapper.hasLimitedStock(10L, List.of(100L), BusinessDay.today())).thenReturn(true);
        when(mapper.lockAvailableDishes(eq(10L), anyList(), eq(BusinessDay.today()), eq(true)))
                .thenReturn(List.of(new DishQuote(100L, "鸡腿饭", new BigDecimal("13.50"), 2, 40L)));
        when(mapper.readPickupNumber(10L, today)).thenReturn(1);
        when(mapper.findLines(7L)).thenReturn(List.of(line));
        when(mapper.findStateEvents(7L)).thenReturn(List.of());

        var request = new Submission(10L, requestId,
                List.of(new RequestedLine(100L, 2, new BigDecimal("13.50"))));

        var detail = service.submit(dinerId, request);

        assertEquals(Status.PREPARING, detail.order().status());
        assertEquals(new BigDecimal("27.00"), detail.order().total());
        assertEquals(1, detail.order().pickupNumber());
        verify(mapper).incrementPickupNumber(10L, today);
        verify(mapper).insertOrder(dinerId, 10L, requestId.toString(), new BigDecimal("27.00"), PaymentMethod.ON_SITE, today, 1);
        verify(mapper).insertLines(7L, List.of(line));
        verify(mapper).reserveStock(7L);
        verify(events).publishEvent(new WaitingDinersChanged(10L));
        verify(mapper).recordState(7L, dinerId, null, Status.PREPARING, null);
    }

    @Test
    void rejectsOrderExceedingStockBeforeCreatingIt() {
        when(mapper.lockDiner(1L)).thenReturn(1L);
        when(mapper.lockStall(10L)).thenReturn(true);
        when(mapper.hasLimitedStock(10L, List.of(100L), BusinessDay.today())).thenReturn(true);
        when(mapper.lockAvailableDishes(10L, List.of(100L), BusinessDay.today(), true))
                .thenReturn(List.of(new DishQuote(100L, "米饭", BigDecimal.ONE, 1, 40L)));
        var request = new Submission(10L, UUID.randomUUID(), List.of(new RequestedLine(100L, 2, BigDecimal.ONE)));
        var error = assertThrows(ResponseStatusException.class, () -> service.submit(1L, request));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(mapper, never()).insertOrder(anyLong(), anyLong(), anyString(), any(), any(), any(), anyInt());
    }

    @Test
    void rejectsDishMissingFromTodaysMenu() {
        when(mapper.lockDiner(1L)).thenReturn(1L);
        when(mapper.lockStall(10L)).thenReturn(true);
        when(mapper.lockAvailableDishes(10L, List.of(100L), BusinessDay.today(), false)).thenReturn(List.of());
        var request = new Submission(10L, UUID.randomUUID(), List.of(new RequestedLine(100L, 1, BigDecimal.ONE)));
        var error = assertThrows(ResponseStatusException.class, () -> service.submit(1L, request));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(mapper, never()).reserveStock(anyLong());
        verify(mapper, never()).insertOrder(anyLong(), anyLong(), anyString(), any(), any(), any(), anyInt());
    }

    @Test
    void rejectsPaymentMethodChangeOnRetry() {
        var requestId = UUID.randomUUID();
        when(mapper.lockDiner(1L)).thenReturn(1L);
        when(mapper.findByRequest(1L, requestId.toString())).thenReturn(summary(7L, Status.PENDING));
        when(mapper.findLines(7L)).thenReturn(List.of(new Orders.Line(100L, "米饭", BigDecimal.ONE, 1, null)));

        var request = new Submission(10L, requestId, List.of(new RequestedLine(100L, 1, BigDecimal.ONE)),
                PaymentMethod.SIMULATED);

        var error = assertThrows(ResponseStatusException.class, () -> service.submit(1L, request));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(mapper, never()).insertOrder(anyLong(), anyLong(), anyString(), any(), any(), any(), anyInt());
    }

    @Test
    void cancelReturnsReservedStockOnlyOnce() {
        when(mapper.cancel(7L, 1L)).thenReturn(1, 0);
        when(mapper.findDinerOrder(7L, 1L)).thenReturn(summary(7L, Status.CANCELLED));
        service.cancel(7L, 1L);
        assertThrows(ResponseStatusException.class, () -> service.cancel(7L, 1L));
        verify(mapper).releaseStock(7L);
        verify(events).publishEvent(new WaitingDinersChanged(10L));
    }

    @Test
    void rejectReturnsStockButAcceptDoesNot() {
        when(mapper.decide(7L, 10L, Status.REJECTED, "缺料")).thenReturn(1);
        when(mapper.findStallOrder(7L, 10L)).thenReturn(summary(7L, Status.REJECTED));
        service.decide(7L, 2L, 10L, Status.REJECTED, "缺料");
        verify(mapper).releaseStock(7L);
        when(mapper.decide(8L, 10L, Status.PREPARING, null)).thenReturn(1);
        when(mapper.findStallOrder(8L, 10L)).thenReturn(summary(8L, Status.PREPARING));
        service.decide(8L, 2L, 10L, Status.PREPARING, null);
        verify(mapper, never()).releaseStock(8L);
    }

    @Test
    void markReadyKeepsTheNumberFromOrderSubmission() {
        var originalDate = BusinessDay.today().minusDays(1);
        when(mapper.lockStallOrder(7L, 10L)).thenReturn(summary(7L, Status.PREPARING, originalDate, 4));
        when(mapper.markReady(7L, 10L, originalDate, 4)).thenReturn(1);
        when(mapper.findStallOrder(7L, 10L)).thenReturn(summary(7L, Status.READY, originalDate, 4));

        var result = service.markReady(7L, 2L, 10L);

        assertEquals(Status.READY, result.status());
        assertEquals(4, result.pickupNumber());
        assertEquals(originalDate, result.pickupBizDate());
        verify(mapper, never()).incrementPickupNumber(anyLong(), any());
        verify(mapper).recordState(7L, 2L, Status.PREPARING, Status.READY, null);
        verify(events, never()).publishEvent(new WaitingDinersChanged(10L));
    }

    @Test
    void markReadyRejectsCancelledOrder() {
        when(mapper.lockStallOrder(7L, 10L)).thenReturn(summary(7L, Status.CANCELLED));

        var error = assertThrows(ResponseStatusException.class, () -> service.markReady(7L, 2L, 10L));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(mapper, never()).markReady(anyLong(), anyLong(), any(), anyInt());
    }

    @Test
    void markReadyNumbersAnExistingPendingOrderWithoutAcceptance() {
        var today = BusinessDay.today();
        when(mapper.lockStallOrder(7L, 10L)).thenReturn(summary(7L, Status.PENDING));
        when(mapper.readPickupNumber(10L, today)).thenReturn(2);
        when(mapper.markReady(7L, 10L, today, 2)).thenReturn(1);
        when(mapper.findStallOrder(7L, 10L)).thenReturn(summary(7L, Status.READY, today, 2));

        var result = service.markReady(7L, 2L, 10L);

        assertEquals(Status.READY, result.status());
        assertEquals(2, result.pickupNumber());
        verify(mapper).incrementPickupNumber(10L, today);
        verify(mapper).recordState(7L, 2L, Status.PENDING, Status.READY, null);
    }

    @Test
    void confirmPickupCompletesReadyOrder() {
        when(mapper.complete(7L, 10L, "123456")).thenReturn(1);
        when(mapper.findStallOrder(7L, 10L)).thenReturn(summary(7L, Status.COMPLETED));

        var result = service.confirmPickup(7L, 10L, 2L, new PickupConfirmation("123456", null, null, null));

        assertEquals(Status.COMPLETED, result.status());
        verify(mapper).recordState(7L, 2L, Status.READY, Status.COMPLETED, null);
        verify(events).publishEvent(new WaitingDinersChanged(10L));
    }

    @Test
    void confirmPickupRejectsUnknownOrder() {
        var error = assertThrows(ResponseStatusException.class,
                () -> service.confirmPickup(7L, 10L, 2L, new PickupConfirmation("000000", null, null, null)));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }

    @Test
    void confirmPickupRejectsCodeForAnotherOrder() {
        when(mapper.findStallOrder(7L, 10L)).thenReturn(summary(7L, Status.READY));

        var error = assertThrows(ResponseStatusException.class,
                () -> service.confirmPickup(7L, 10L, 2L, new PickupConfirmation("654321", null, null, null)));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(mapper).complete(7L, 10L, "654321");
    }

    @Test
    void voidOrderRecordsReason() {
        when(mapper.lockStallOrder(7L, 10L)).thenReturn(summary(7L, Status.READY));
        when(mapper.voidOrder(7L, 10L, "设备故障")).thenReturn(1);
        when(mapper.findStallOrder(7L, 10L)).thenReturn(summary(7L, Status.VOIDED));

        var result = service.voidOrder(7L, 2L, 10L, "设备故障");

        assertEquals(Status.VOIDED, result.status());
        verify(mapper).releaseStock(7L);
        verify(mapper).recordState(7L, 2L, Status.READY, Status.VOIDED, "设备故障");
        verify(events).publishEvent(new WaitingDinersChanged(10L));
    }

    @Test
    void noShowOnlyFromReady() {
        when(mapper.lockStallOrder(7L, 10L)).thenReturn(summary(7L, Status.READY));
        when(mapper.markNoShow(7L, 10L)).thenReturn(1);
        when(mapper.findStallOrder(7L, 10L)).thenReturn(summary(7L, Status.NO_SHOW));

        var result = service.markNoShow(7L, 2L, 10L);

        assertEquals(Status.NO_SHOW, result.status());
        verify(mapper).releaseStock(7L);
        verify(mapper).recordState(7L, 2L, Status.READY, Status.NO_SHOW, null);
        verify(events).publishEvent(new WaitingDinersChanged(10L));
    }
}
