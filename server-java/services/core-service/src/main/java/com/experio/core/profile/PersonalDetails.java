package com.experio.core.profile;

import com.experio.core.common.text.TextLists;
import com.experio.core.common.text.Texts;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * Personal data job portals ask for. Owner-only: it is returned in the owner's profile and nowhere
 * else (not in the public profile, not in events to other services).
 *
 * @param equalOpportunity free text the user chooses to share (e.g. gender or category), never required
 */
public record PersonalDetails(
        @Past LocalDate dateOfBirth,
        @Size(max = 100) String nationality,
        @Size(max = 100) String equalOpportunity,
        @Size(max = 10) List<@Size(max = 100) String> countriesOfResidency,
        @Size(max = 10) List<@Size(max = 100) String> workPermitCountries,
        Boolean speciallyAbled
) {
    public PersonalDetails {
        nationality = Texts.trimToNull(nationality);
        equalOpportunity = Texts.trimToNull(equalOpportunity);
        countriesOfResidency = TextLists.clean(countriesOfResidency);
        workPermitCountries = TextLists.clean(workPermitCountries);
    }
}
