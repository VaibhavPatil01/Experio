package com.experio.core.common.media;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;

/**
 * File types recognised by their first bytes ("magic numbers"), never by the file name or the
 * Content-Type header: both are chosen by the client, so a script renamed to photo.png would pass.
 */
public enum FileType {
    PNG("png"), JPEG("jpg"), WEBP("webp"), PDF("pdf"), DOCX("docx");

    public static final Set<FileType> IMAGES = Set.of(PNG, JPEG, WEBP);
    public static final Set<FileType> DOCUMENTS = Set.of(PDF, DOCX);

    private static final byte[] DOCX_MARKER = "word/document.xml".getBytes(StandardCharsets.US_ASCII);

    private final String extension;

    FileType(String extension) {
        this.extension = extension;
    }

    public String extension() {
        return extension;
    }

    public static Optional<FileType> detect(byte[] bytes) {
        if (startsWith(bytes, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return Optional.of(PNG);
        }
        if (startsWith(bytes, 0xFF, 0xD8, 0xFF)) {
            return Optional.of(JPEG);
        }
        if (startsWith(bytes, 'R', 'I', 'F', 'F') && bytes.length >= 12
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return Optional.of(WEBP);
        }
        if (startsWith(bytes, '%', 'P', 'D', 'F', '-')) {
            return Optional.of(PDF);
        }
        // DOCX is a ZIP archive; any ZIP starts with PK\3\4, a Word document also contains this entry
        if (startsWith(bytes, 'P', 'K', 0x03, 0x04) && contains(bytes, DOCX_MARKER)) {
            return Optional.of(DOCX);
        }
        return Optional.empty();
    }

    private static boolean startsWith(byte[] bytes, int... prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if ((bytes[i] & 0xFF) != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean contains(byte[] bytes, byte[] marker) {
        outer:
        for (int i = 0; i <= bytes.length - marker.length; i++) {
            for (int j = 0; j < marker.length; j++) {
                if (bytes[i + j] != marker[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}
