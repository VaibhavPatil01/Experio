package com.experio.core.profile;

import com.experio.core.common.media.FileType;
import com.experio.core.common.media.InvalidUploadException;
import com.experio.core.common.media.MediaStorage;
import com.experio.core.user.User;
import com.experio.core.user.UserDeletedEvent;
import com.experio.core.user.UserNotFoundException;
import com.experio.core.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Set;
import java.util.UUID;

/**
 * Profile picture and resume files.
 * <p>
 * <b>Upload first, then a short transaction.</b> The upload can take seconds; holding a database
 * transaction (and its connection) open that long would starve other requests. If the transaction
 * then fails, nothing is left behind: files live under fixed ids per user, and the next upload
 * simply overwrites them.
 */
@Service
public class ProfileMediaService {

    static final long MAX_AVATAR_BYTES = 2L * 1024 * 1024;
    static final long MAX_RESUME_BYTES = 5L * 1024 * 1024;

    private static final Logger log = LoggerFactory.getLogger(ProfileMediaService.class);

    private final MediaStorage storage;
    private final UserRepository users;
    private final UserProfileRepository profiles;
    private final TransactionTemplate transaction;
    private final Clock clock;

    ProfileMediaService(MediaStorage storage, UserRepository users, UserProfileRepository profiles,
                        TransactionTemplate transaction, Clock clock) {
        this.storage = storage;
        this.users = users;
        this.profiles = profiles;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** @return the new public URL of the picture */
    String replaceAvatar(UUID userId, byte[] content) {
        FileType type = accepted(content, FileType.IMAGES, MAX_AVATAR_BYTES, "a PNG, JPEG or WebP image");
        String url = storage.store(avatarId(userId), MediaStorage.Kind.IMAGE, content, "avatar." + type.extension());
        transaction.executeWithoutResult(status -> user(userId).changeAvatar(url));
        return url;
    }

    void removeAvatar(UUID userId) {
        storage.delete(avatarId(userId), MediaStorage.Kind.IMAGE);
        transaction.executeWithoutResult(status -> user(userId).changeAvatar(null));
    }

    ResumeFile replaceResume(UUID userId, byte[] content, String originalName) {
        FileType type = accepted(content, FileType.DOCUMENTS, MAX_RESUME_BYTES, "a PDF or DOCX document");
        String fileName = cleanFileName(originalName, type);
        // The id keeps the extension: "raw" files are served as-is, and the URL tells browsers the type
        String url = storage.store(resumeId(userId, type), MediaStorage.Kind.DOCUMENT, content, fileName);
        String previousUrl = transaction.execute(status -> {
            UserProfile profile = profile(userId);
            String previous = profile.getResumeUrl();
            profile.attachResume(url, fileName, clock.instant());
            return previous;
        });
        // A PDF replaced by a DOCX (or the reverse) lives under another id: remove the old one
        for (FileType other : FileType.DOCUMENTS) {
            if (other != type && previousUrl != null && previousUrl.endsWith("." + other.extension())) {
                storage.delete(resumeId(userId, other), MediaStorage.Kind.DOCUMENT);
            }
        }
        return new ResumeFile(url, fileName);
    }

    void removeResume(UUID userId) {
        for (FileType type : FileType.DOCUMENTS) {
            storage.delete(resumeId(userId, type), MediaStorage.Kind.DOCUMENT);
        }
        transaction.executeWithoutResult(status -> profile(userId).removeResume(clock.instant()));
    }

    /**
     * A deleted account takes its files with it (after the deletion commits). Best effort: a failure
     * is logged for a human, it does not bring the account back.
     */
    @TransactionalEventListener
    void onUserDeleted(UserDeletedEvent event) {
        try {
            storage.delete(avatarId(event.userId()), MediaStorage.Kind.IMAGE);
            for (FileType type : FileType.DOCUMENTS) {
                storage.delete(resumeId(event.userId(), type), MediaStorage.Kind.DOCUMENT);
            }
        } catch (RuntimeException e) {
            log.warn("Could not delete the files of deleted account {}: {}", event.userId(), e.getMessage());
        }
    }

    private static FileType accepted(byte[] content, Set<FileType> allowed, long maxBytes, String expected) {
        if (content.length > maxBytes) {
            throw InvalidUploadException.tooLarge(content.length, maxBytes);
        }
        return FileType.detect(content).filter(allowed::contains)
                .orElseThrow(() -> InvalidUploadException.unsupportedType(expected));
    }

    /** Only a plain, readable name is kept (it is shown to the owner and used for downloads). */
    static String cleanFileName(String originalName, FileType type) {
        String name = originalName == null ? "" : originalName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"<>|?*:]", "").strip();
        if (name.isEmpty()) {
            name = "resume";
        }
        if (name.length() > 200) {
            name = name.substring(0, 200);
        }
        String extension = "." + type.extension();
        return name.toLowerCase().endsWith(extension) ? name : name + extension;
    }

    private static String avatarId(UUID userId) {
        return "avatars/" + userId;
    }

    private static String resumeId(UUID userId, FileType type) {
        return "resumes/" + userId + "." + type.extension();
    }

    private User user(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
    }

    private UserProfile profile(UUID userId) {
        return profiles.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
    }
}
