package com.experio.core.profile;

import com.experio.core.common.text.Texts;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record Award(
        @NotBlank @Size(max = 150) String title,
        @Size(max = 1000) String description
) {

    public Award {
        title = Texts.trimToNull(title);
        description = Texts.trimToNull(description);
    }
}
