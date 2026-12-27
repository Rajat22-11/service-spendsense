package com.spendsense.ledger.friend;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;

/** A name owned by a user. Friends do not log in. */
@Entity
@Getter
public class Friend {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    private String name;
    private boolean active;

    protected Friend() {
    }

    Friend(Long userId, String name) {
        this.userId = userId;
        this.name = name;
        this.active = true;
    }

    void rename(String name) {
        this.name = name;
    }

    void setActive(boolean active) {
        this.active = active;
    }
}
