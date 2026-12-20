package com.experio.core.profile;

import com.experio.core.common.text.Texts;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.YearMonth;

/**
 * One job. {@code endDate == null} means the user still works there.
 * {@link YearMonth} is serialized as {@code "2024-06"}: a CV never needs the exact day.
 */
public record WorkExperience(
        @NotBlank @Size(max = 150) String title,
        @NotBlank @Size(max = 150) String company,
        EmploymentType employmentType,
        @Size(max = 100) String location,
        @NotNull @PastOrPresent YearMonth startDate,
        @PastOrPresent YearMonth endDate,
        @Size(max = 2000) String description,
        // Added later: entries stored before have no "industry" in their JSON and read back as null
        @Size(max = 100) String industry
) {

    public WorkExperience {
        title = Texts.trimToNull(title);
        company = Texts.trimToNull(company);
        location = Texts.trimToNull(location);
        description = Texts.trimToNull(description);
        industry = Texts.trimToNull(industry);
    }

    @JsonIgnore
    @AssertTrue(message = "endDate must not be before startDate")
    public boolean isDateRangeValid() {
        return startDate == null || endDate == null || !endDate.isBefore(startDate);
    }
}
