package com.experio.core.profile;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

/**
 * Profile picture and resume: multipart uploads with one part named "file".
 * Uploading again replaces the file. These change the profile, so its ETag/version changes too.
 */
@RestController
@RequestMapping("/api/{version}/users/me")
class ProfileMediaController {

    record AvatarResponse(String avatarUrl) {
    }

    private final ProfileMediaService media;

    ProfileMediaController(ProfileMediaService media) {
        this.media = media;
    }

    @PutMapping(path = "/avatar", version = "1", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    AvatarResponse uploadAvatar(@AuthenticationPrincipal Jwt jwt, @RequestParam("file") MultipartFile file) throws IOException {
        return new AvatarResponse(media.replaceAvatar(userId(jwt), file.getBytes()));
    }

    @DeleteMapping(path = "/avatar", version = "1")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeAvatar(@AuthenticationPrincipal Jwt jwt) {
        media.removeAvatar(userId(jwt));
    }

    @PutMapping(path = "/resume", version = "1", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResumeFile uploadResume(@AuthenticationPrincipal Jwt jwt, @RequestParam("file") MultipartFile file) throws IOException {
        return media.replaceResume(userId(jwt), file.getBytes(), file.getOriginalFilename());
    }

    @DeleteMapping(path = "/resume", version = "1")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeResume(@AuthenticationPrincipal Jwt jwt) {
        media.removeResume(userId(jwt));
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
