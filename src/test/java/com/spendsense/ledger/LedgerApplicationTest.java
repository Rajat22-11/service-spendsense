package com.spendsense.ledger;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LedgerApplicationTest extends IntegrationTest {

    /** Entities are validated against the schema at startup, so a running context proves the mapping. */
    @Test
    void startsOnTheMigratedSchema() {
        assertThat(jdbc.sql("select version from flyway_schema_history where success").query(String.class).list())
                .containsExactly("1", "2");
    }
}
