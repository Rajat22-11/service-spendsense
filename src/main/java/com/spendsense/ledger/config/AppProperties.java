package com.spendsense.ledger.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("app")
public record AppProperties(Owner owner, String corsOrigin, String topic, Retry retry) {

    /** The first admin, created when there are no users. */
    public record Owner(String email, String passwordHash, String mailboxId) {

        /** Keeps the hash out of logs. */
        @Override
        public String toString() {
            return "Owner[mailboxId=" + mailboxId + "]";
        }
    }

    /** Waiting time between attempts to store an event. */
    public record Retry(Duration initialInterval, Duration maxInterval) {
    }
}
