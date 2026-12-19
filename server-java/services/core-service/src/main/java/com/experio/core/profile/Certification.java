package com.experio.core.profile;

import com.experio.core.common.text.Texts;
import com.experio.core.common.validation.HttpUrl;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.YearMonth;

public record Certification(
        @NotBlank @Size(max = 150) String name,
        @Size(max = 150) String issuer,
        @PastOrPresent YearMonth issuedOn,
        @HttpUrl String credentialUrl
) {

    public Certification {
        name = Texts.trimToNull(name);
        issuer = Texts.trimToNull(issuer);
        credentialUrl = Texts.trimToNull(credentialUrl);
    }
}
