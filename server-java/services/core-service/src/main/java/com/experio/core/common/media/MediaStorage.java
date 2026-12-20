package com.experio.core.common.media;

/**
 * Stores files where browsers can fetch them directly (a CDN), so file bytes never flow through
 * this service when they are viewed.
 */
public interface MediaStorage {

    enum Kind { IMAGE, DOCUMENT }

    /**
     * Stores the file under {@code id}, replacing whatever was stored under it before.
     *
     * @return the public URL; it changes with every upload, so browsers and CDNs never show the old file
     */
    String store(String id, Kind kind, byte[] content, String fileName);

    /** Deleting a file that does not exist is not an error. */
    void delete(String id, Kind kind);
}
