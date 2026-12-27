package com.spendsense.ledger.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Sign-up. Exists only when it is turned on, so that every request to it is otherwise a 404. */
@RestController
@ConditionalOnBooleanProperty("app.registration-enabled")
@RequestMapping("/api/auth")
public class AuthController {

    record Registration(@NotBlank @Email String email, @NotBlank String password, @NotBlank String displayName) {
    }

    private final UserService users;

    public AuthController(UserService users) {
        this.users = users;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    UserResponse register(@Valid @RequestBody Registration registration) {
        return UserResponse.from(users.create(registration.email(), registration.password(),
                registration.displayName()));
    }
}
