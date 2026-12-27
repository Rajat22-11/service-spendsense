package com.spendsense.ledger.config;

import com.spendsense.ledger.user.UserService;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * Creates the first admin. Runs before the Kafka listener starts, which an ApplicationRunner would not:
 * events consumed before the owner's mailbox exists would all fail.
 */
@Component
public class OwnerBootstrap implements SmartInitializingSingleton {

    private final UserService users;
    private final AppProperties properties;

    public OwnerBootstrap(UserService users, AppProperties properties) {
        this.users = users;
        this.properties = properties;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (users.anyExist()) {
            return;
        }
        AppProperties.Owner owner = properties.owner();
        require(owner.email(), "APP_OWNER_EMAIL");
        require(owner.passwordHash(), "APP_OWNER_PASSWORD_HASH");
        require(owner.mailboxId(), "APP_OWNER_MAILBOX_ID");
        if (!owner.passwordHash().startsWith("{bcrypt}")) {
            throw new IllegalStateException("APP_OWNER_PASSWORD_HASH must start with {bcrypt}");
        }
        users.createOwner(owner.email(), owner.passwordHash(), owner.mailboxId());
    }

    private static void require(String value, String variable) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(variable + " must be set, because there are no users yet");
        }
    }
}
