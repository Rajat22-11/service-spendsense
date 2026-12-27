package com.spendsense.ledger.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** For admins only. */
@RestController
@RequestMapping("/api/admin/users")
public class UserController {

    record Activation(@NotNull Boolean active) {
    }

    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
    }

    @GetMapping
    Page<UserResponse> list(Pageable page) {
        return users.list(page);
    }

    @PatchMapping("/{id}")
    UserResponse setActive(@PathVariable Long id, @Valid @RequestBody Activation change) {
        return users.setActive(id, change.active());
    }
}
