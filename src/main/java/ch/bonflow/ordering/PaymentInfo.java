package ch.bonflow.ordering;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/**
 * How the submission was paid. The server computes the amount from the article prices;
 * {@code tendered} (amount handed over) is required for the cash method and ignored otherwise.
 */
public record PaymentInfo(@NotNull Long methodId, @DecimalMin("0") BigDecimal tendered) {
}
