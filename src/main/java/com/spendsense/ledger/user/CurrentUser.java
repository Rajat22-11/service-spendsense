package com.spendsense.ledger.user;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/** The logged-in user. The only source of the user id outside the admin endpoints. */
public record CurrentUser(Long id, String email, String passwordHash, Role role, boolean active)
        implements UserDetails {

    public static CurrentUser of(User user) {
        return new CurrentUser(user.getId(), user.getEmail(), user.getPasswordHash(), user.getRole(),
                user.isActive());
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public boolean isEnabled() {
        return active;
    }

    /** Keeps the email and the hash out of logs. */
    @Override
    public String toString() {
        return "CurrentUser[id=" + id + "]";
    }
}
