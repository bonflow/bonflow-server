package ch.bonflow.ordering;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Payments of a period: totals per payment method and the single payments. Amounts are the
 * ordered amounts; cancelled items are not deducted.
 */
public record PaymentReport(List<MethodTotal> methods, int count, BigDecimal total, List<Line> lines) {

    public record MethodTotal(String methodName, int count, BigDecimal amount) {
    }

    /** {@code tendered} and {@code change} are only set for cash. */
    public record Line(Instant paidAt, UUID orderId, String tableLabel, String waiterName, String methodName,
            BigDecimal amount, BigDecimal tendered, BigDecimal change) {
    }
}
