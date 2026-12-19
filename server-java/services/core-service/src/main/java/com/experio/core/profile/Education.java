package com.experio.core.profile;

import com.experio.core.common.text.Texts;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * One education entry. Stored inside the profile's {@code education} JSONB array.
 * <p>
 * The same record is the request body, the stored JSON and the response. That is fine for a value
 * object, but remember: the component names are now also the JSON keys stored in the database,
 * so renaming a component needs a data migration, just like renaming a column.
 */
public record Education(
        @NotBlank @Size(max = 150) String degree,
        @NotBlank @Size(max = 150) String institution,
        @Size(max = 100) String fieldOfStudy,
        @Min(1950) @Max(2100) Integer startYear,
        @Min(1950) @Max(2100) Integer endYear,
        @Size(max = 20) String grade
) {

    // Compact constructor: runs before validation, for JSON from the client and from the database alike
    public Education {
        degree = Texts.trimToNull(degree);
        institution = Texts.trimToNull(institution);
        fieldOfStudy = Texts.trimToNull(fieldOfStudy);
        grade = Texts.trimToNull(grade);
    }

    @JsonIgnore
    @AssertTrue(message = "endYear must not be before startYear")
    public boolean isYearRangeValid() {
        return startYear == null || endYear == null || endYear >= startYear;
    }
}
