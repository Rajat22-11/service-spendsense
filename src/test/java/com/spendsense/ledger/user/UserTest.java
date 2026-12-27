package com.spendsense.ledger.user;

import com.spendsense.ledger.IntegrationTest;
import com.spendsense.ledger.common.ConflictException;
import com.spendsense.ledger.config.AppProperties;
import com.spendsense.ledger.config.OwnerBootstrap;
import com.spendsense.ledger.ingest.EventImporter;
import com.spendsense.ledger.ingest.TestEvents;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserTest extends IntegrationTest {

    @Autowired
    private EventImporter importer;

    @Test
    void storesABcryptHash() {
        users.create("asha@example.test", PASSWORD, "Asha");

        String stored = jdbc.sql("select password_hash from users").query(String.class).single();
        assertThat(stored).startsWith("{bcrypt}");
        assertThat(new BCryptPasswordEncoder().matches(PASSWORD, stored.substring("{bcrypt}".length()))).isTrue();
    }

    @Test
    void rejectsPasswordsBcryptCannotHold() {
        for (String password : new String[]{"", "  ", "x".repeat(73), "é".repeat(37)}) {
            assertThatThrownBy(() -> users.create("asha@example.test", password, "Asha"))
                    .isInstanceOf(ResponseStatusException.class);
        }
        assertThat(count("users")).isZero();
        assertThat(users.create("asha@example.test", "x".repeat(72), "Asha").getId()).isNotNull();
    }

    @Test
    void rejectsTheSameEmailInAnotherCase() {
        user("asha");
        assertThatThrownBy(() -> users.create("ASHA@example.test", PASSWORD, "Other"))
                .isInstanceOf(ConflictException.class);
        assertThat(count("users")).isOne();
    }

    @Test
    void profileHoldsNoHash() {
        Reply reply = get(user("asha"), "/api/me");
        assertThat(reply.text("email")).isEqualTo("asha@example.test");
        assertThat(reply.text("role")).isEqualTo("USER");
        assertThat(reply.body().toString()).doesNotContain("bcrypt", "assword");
    }

    @Test
    void everyUserGetsTheirOwnDefaultCategories() {
        TestUser asha = user("asha");
        TestUser bela = user("bela");
        assertThat(categories(asha)).isEqualTo(21);
        jdbc.sql("update category set name = 'Food' where user_id = ? and name = 'Food & Dining'")
                .param(asha.id()).update();
        assertThat(jdbc.sql("select count(*) from category where user_id = ? and name = 'Food & Dining'")
                .param(bela.id()).query(Long.class).single()).isOne();
    }

    @Test
    void createsTheOwnerOnce() {
        start("owner@example.test", HASH);
        start("changed@example.test", HASH);

        assertThat(jdbc.sql("select email || ' ' || role || ' ' || active from users").query(String.class).list())
                .containsExactly("owner@example.test ADMIN true");
        assertThat(jdbc.sql("select mailbox_id from mailbox").query(String.class).list()).containsExactly("primary");
        assertThat(count("category")).isEqualTo(21);
        assertThat(call("owner@example.test", PASSWORD, HttpMethod.GET, "/api/me", null).status()).isEqualTo(200);
    }

    @Test
    void doesNotStartWithoutTheOwnerValues() {
        assertThatThrownBy(() -> start("", HASH)).hasMessageContaining("APP_OWNER_EMAIL");
        assertThatThrownBy(() -> start("owner@example.test", null)).hasMessageContaining("APP_OWNER_PASSWORD_HASH");
        assertThatThrownBy(() -> start("owner@example.test", "plain")).hasMessageContaining("{bcrypt}")
                .hasMessageNotContaining("plain");
        assertThat(count("users")).isZero();

        user("asha");
        start("", "");
        assertThat(count("users")).isOne();
    }

    @Test
    void changesThePasswordOnlyWithTheCurrentOne() {
        TestUser asha = user("asha");
        String path = "/api/me/password";
        assertThat(put(asha, path, "{\"currentPassword\": \"wrong\", \"newPassword\": \"new secret\"}").status())
                .isEqualTo(400);
        assertThat(put(asha, path, "{\"currentPassword\": \"" + PASSWORD + "\", \"newPassword\": \" \"}").status())
                .isEqualTo(400);
        assertThat(get(asha, "/api/me").status()).isEqualTo(200);

        assertThat(put(asha, path, "{\"currentPassword\": \"" + PASSWORD + "\", \"newPassword\": \"new secret\"}")
                .status()).isEqualTo(204);
        assertThat(get(asha, "/api/me").status()).isEqualTo(401);
        assertThat(call(asha.email(), "new secret", HttpMethod.GET, "/api/me", null).status()).isEqualTo(200);
    }

    @Test
    void deletingAnAccountRemovesAllOfItsDataAndNothingElse() {
        List<String> tables = List.of("users", "mailbox", "account", "category", "txn", "friend", "split",
                "settlement", "card_statement", "ingestion_failure");
        TestUser bela = populated("bela");
        Map<String, Long> before = tables.stream().collect(Collectors.toMap(t -> t, this::count));
        assertThat(before.values()).doesNotContain(0L);
        TestUser asha = populated("asha");
        assertThat(count("settlement")).isEqualTo(2 * before.get("settlement"));

        assertThat(delete(asha, "/api/me").status()).isEqualTo(204);

        assertThat(tables.stream().collect(Collectors.toMap(t -> t, this::count))).isEqualTo(before);
        assertThat(get(asha, "/api/me").status()).isEqualTo(401);
        assertThat(get(bela, "/api/transactions").content()).hasSize(2);
        assertThat(delete(bela, "/api/me").status()).isEqualTo(204);
        assertThat(tables.stream().mapToLong(this::count).sum()).isZero();
    }

    @Test
    void anAdminMapsAndUnmapsMailboxes() {
        TestUser admin = admin("admin");
        TestUser asha = user("asha");
        String mapping = "{\"userId\": " + asha.id() + ", \"mailboxId\": \"second\"}";
        Reply mapped = post(admin, "/api/admin/mailboxes", mapping);
        assertThat(mapped.status()).isEqualTo(201);
        assertThat(get(admin, "/api/admin/mailboxes").content()).hasSize(3);
        TestEvents.store(importer, TestEvents.debit("second", "k1"));
        assertThat(get(asha, "/api/transactions").content()).hasSize(1);

        assertThat(post(admin, "/api/admin/mailboxes", mapping).status()).isEqualTo(409);
        assertThat(post(admin, "/api/admin/mailboxes", "{\"userId\": 999, \"mailboxId\": \"third\"}").status())
                .isEqualTo(404);
        assertThat(post(admin, "/api/admin/mailboxes", "{\"userId\": 1, \"mailboxId\": \" \"}").status())
                .isEqualTo(400);

        assertThat(delete(admin, "/api/admin/mailboxes/" + mapped.id()).status()).isEqualTo(204);
        assertThat(delete(admin, "/api/admin/mailboxes/" + mapped.id()).status()).isEqualTo(404);
        TestEvents.store(importer, TestEvents.debit("second", "k2"));
        assertThat(get(asha, "/api/transactions").content()).hasSize(1);
        assertThat(jdbc.sql("select reason from ingestion_failure").query(String.class).list())
                .containsExactly("UNKNOWN_MAILBOX");
    }

    /** A user with at least one row in every table. */
    private TestUser populated(String name) {
        TestUser user = user(name);
        TestEvents.store(importer, TestEvents.debit(name, "d"));
        TestEvents.store(importer, TestEvents.credit(name, "c"));
        TestEvents.store(importer, TestEvents.card(TestEvents.statement(name, "2026-11"), "1234", "PIXEL"));
        TestEvents.store(importer, TestEvents.set(TestEvents.debit(name, "x"), "transaction.amount", "0"));
        long friend = post(user, "/api/friends", "{\"name\": \"Ravi\"}").id();
        var rows = get(user, "/api/transactions").content();
        long credit = rows.get(0).get("id").asLong();
        long debit = rows.get(1).get("id").asLong();
        long category = get(user, "/api/categories").content().get(0).get("id").asLong();
        assertThat(patch(user, "/api/transactions/" + debit, "{\"version\": 0, \"categoryId\": " + category + "}")
                .status()).isEqualTo(200);
        assertThat(put(user, "/api/transactions/" + debit + "/splits",
                "[{\"friendId\": " + friend + ", \"amount\": \"10.00\"}]").status()).isEqualTo(200);
        String repayment = "{\"friendId\": " + friend + ", \"amount\": \"5\", \"settledOn\": \"2026-12-06\"";
        assertThat(post(user, "/api/settlements", repayment + "}").status()).isEqualTo(201);
        assertThat(post(user, "/api/settlements", repayment + ", \"txnId\": " + credit + "}").status()).isEqualTo(201);
        return user;
    }

    private void start(String email, String hash) {
        new OwnerBootstrap(users, new AppProperties(new AppProperties.Owner(email, hash, "primary"), null, null, null))
                .afterSingletonsInstantiated();
    }

    private long categories(TestUser user) {
        return jdbc.sql("select count(*) from category where user_id = ?").param(user.id()).query(Long.class)
                .single();
    }
}
