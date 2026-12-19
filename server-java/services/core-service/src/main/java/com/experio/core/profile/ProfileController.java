package com.experio.core.profile;

import com.experio.core.common.security.CurrentUser;
import com.experio.core.common.web.ETags;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * {@code /users/me/profile} for the owner, {@code /users/{id}/profile} for everyone.
 * A user's posts are already served by the feed: {@code GET /posts?author={id}}.
 */
@RestController
@RequestMapping("/api/{version}/users")
class ProfileController {

    private final ProfileService profileService;

    ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping(path = "/me/profile", version = "1")
    ResponseEntity<MyProfileResponse> mine(@AuthenticationPrincipal Jwt jwt) {
        MyProfileResponse profile = profileService.mine(CurrentUser.from(jwt).id());
        return ResponseEntity.ok().eTag(ETags.of(profile.version())).body(profile);
    }

    @PutMapping(path = "/me/profile", version = "1")
    ResponseEntity<MyProfileResponse> replaceMine(@AuthenticationPrincipal Jwt jwt,
                                                  @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
                                                  @Valid @RequestBody ProfileRequest request) {
        MyProfileResponse profile = profileService.replaceMine(
                CurrentUser.from(jwt).id(), ETags.parseIfMatch(ifMatch), request);
        return ResponseEntity.ok().eTag(ETags.of(profile.version())).body(profile);
    }

    // A literal segment beats a template, so "/me/profile" never lands here
    @GetMapping(path = "/{userId}/profile", version = "1")
    PublicProfileResponse publicProfile(@PathVariable UUID userId) {
        return profileService.publicProfile(userId);
    }
}
