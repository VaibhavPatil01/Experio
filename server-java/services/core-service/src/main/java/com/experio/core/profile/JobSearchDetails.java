package com.experio.core.profile;

import com.experio.core.common.text.Texts;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.Locale;


/**
 * Where the user stands in a job search. Owner-only, like {@link PersonalDetails}.
 *
 * @param currentAnnualSalary in whole units of {@code currency}, per year
 * @param currency            ISO 4217 code, e.g. INR; required when a salary is given
 * @param noticePeriod        free text: "Immediate", "30 days", "Serving notice"...
 */
public record JobSearchDetails(
        @PositiveOrZero Long currentAnnualSalary,
        @Pattern(regexp = "[A-Z]{3}", message = "must be a 3-letter ISO currency code") String currency,
        @Size(max = 50) String noticePeriod
) {
    public JobSearchDetails {
        currency = Texts.trimToNull(currency);
        currency = currency == null ? null : currency.toUpperCase(Locale.ROOT);
        noticePeriod = Texts.trimToNull(noticePeriod);
    }

    @JsonIgnore
    @AssertTrue(message = "currency is required with a salary")
    public boolean isCurrencyGivenForSalary() {
        return currentAnnualSalary == null || currency != null;
    }
}
