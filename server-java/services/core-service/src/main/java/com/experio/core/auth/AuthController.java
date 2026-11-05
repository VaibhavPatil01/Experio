package com.experio.core.auth;

import com.experio.core.user.User;
import com.experio.core.user.UserResponse;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/{version}/auth")
public class AuthController {

    private final RegistrationService registrationService;
    public AuthController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }
    @PostMapping(path = "/register", version = "1")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest request) {
        User user = registrationService.register(request.email(), request.displayName(), request.password());
        return UserResponse.from(user);
    }
}
