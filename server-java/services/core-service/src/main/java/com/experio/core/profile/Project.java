package com.experio.core.profile;

import com.experio.core.common.text.Texts;
import com.experio.core.common.validation.HttpUrl;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record Project(
        @NotBlank @Size(max = 150) String title,
        @Size(max = 2000) String description,
        @HttpUrl String url
) {

    public Project {
        title = Texts.trimToNull(title);
        description = Texts.trimToNull(description);
        url = Texts.trimToNull(url);
    }
}
