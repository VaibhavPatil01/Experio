package com.experio.core.profile;

import com.experio.core.common.text.Texts;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Booleans are wrappers on purpose: Jackson 3 rejects a JSON null for a primitive, and a client may
 * leave them out. The constructor turns "not sent" into {@code false}, so they are never null afterwards.
 */
public record LanguageSkill(
        @NotBlank @Size(max = 50) String language,
        Proficiency proficiency,
        Boolean read,
        Boolean write,
        Boolean speak
) {

    public LanguageSkill {
        language = Texts.trimToNull(language);
        read = Boolean.TRUE.equals(read);
        write = Boolean.TRUE.equals(write);
        speak = Boolean.TRUE.equals(speak);
    }
}
