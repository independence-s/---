package cn.edu.nuist.canteen.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

final class Orders {

    private Orders() {
    }

    enum Status {
        PENDING, PREPARING, READY, COMPLETED, CANCELLED, REJECTED, VOIDED, NO_SHOW
    }

    enum PaymentMethod {
        ON_SITE, SIMULATED
    }

    record Summary(long id, long stallId, String stallName, String canteenName, int floorNumber,
                   Status status, BigDecimal total, String reason, String pickupCode,
                   Instant deliveredAt, Instant createdAt, PaymentMethod paymentMethod,
                   LocalDate pickupBizDate, Integer pickupNumber) {
    }

    record StateEvent(long id, long actorId, String actorUsername, Status previousStatus, Status newStatus,
                      String reason, Instant createdAt) {
    }

    record Detail(Summary order, List<Line> items, List<StateEvent> events) {
    }

    record Line(long dishId, String dishName, BigDecimal unitPrice, int quantity, Long dailyStockId) {
        BigDecimal subtotal() {
            return unitPrice.multiply(BigDecimal.valueOf(quantity));
        }
    }

    record DishQuote(long dishId, String dishName, BigDecimal unitPrice, Integer stock, long dailyStockId) {
    }

    record Submission(
            @NotNull @Positive Long stallId,
            @NotNull UUID requestId,
            @NotEmpty List<@NotNull @Valid RequestedLine> items,
            PaymentMethod paymentMethod) {
        Submission {
            if (paymentMethod == null) paymentMethod = PaymentMethod.ON_SITE;
        }

        Submission(Long stallId, UUID requestId, List<RequestedLine> items) {
            this(stallId, requestId, items, PaymentMethod.ON_SITE);
        }
    }

    record RequestedLine(
            @NotNull @Positive Long dishId,
            @NotNull @Positive Integer quantity,
            @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal expectedPrice) {
    }

    record Rejection(@NotBlank @Size(max = 240) String reason) {
    }

    record Voiding(@NotBlank @Size(max = 240) String reason) {
    }

    record PickupConfirmation(@Pattern(regexp = "[0-9]{6}") String pickupCode,
                              LocalDate pickupBizDate, @Positive Integer pickupNumber, Boolean orderPageChecked) {
        @AssertTrue(message = "请核对学生订单页后确认取餐")
        public boolean isValid() {
            if (pickupCode != null) {
                return pickupBizDate == null && pickupNumber == null;
            }
            return pickupBizDate != null && pickupNumber != null && Boolean.TRUE.equals(orderPageChecked);
        }
    }

    record NoShow(@AssertTrue(message = "请确认本餐段已结束") boolean mealEnded) {
    }
}
