package com.spendsense.ledger.user;

import java.time.Instant;

public record UserResponse(Long id, String email, String displayName, Role role, boolean active, Instant createdAt) {

    static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getDisplayName(), user.getRole(),
                user.isActive(), user.getCreatedAt());
    }
}
