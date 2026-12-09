package ro.ticketing.platform.event;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/** Same limits as the column: NUMERIC(10,2) = at most 8 digits before the point and 2 after. */
record SetPriceRequest(
        @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal price
) {
}
