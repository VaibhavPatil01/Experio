package com.experio.core.post;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.util.stream.Stream;

/** Salary as sent and returned by the API. Amounts are exact decimals (max 13 digits + 2 decimals). */
public record SalaryDto(
        @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal base,
        @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal bonus,
        @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal stocks,
        @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal totalCtc,
        @Pattern(regexp = "^[A-Z]{3}$", message = "must be a 3-letter ISO currency code, e.g. INR") String currency
) {

    /** Cross-field rule: an amount without a currency is meaningless. Validation only, not part of the JSON. */
    @JsonIgnore
    @AssertTrue(message = "currency is required when any amount is given")
    public boolean isCurrencyGivenForAmounts() {
        boolean anyAmount = Stream.of(base, bonus, stocks, totalCtc).anyMatch(amount -> amount != null);
        return !anyAmount || currency != null;
    }

    Salary toSalary() {
        return new Salary(base, bonus, stocks, totalCtc, currency);
    }

    static SalaryDto from(Salary salary) {
        return salary == null ? null
                : new SalaryDto(salary.base(), salary.bonus(), salary.stocks(), salary.totalCtc(), salary.currency());
    }
}
