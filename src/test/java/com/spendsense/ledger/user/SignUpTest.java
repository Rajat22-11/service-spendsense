package com.spendsense.ledger.user;

import com.spendsense.ledger.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Sign-up turned on. {@code SecurityTest} covers the default. */
@TestPropertySource(properties = "APP_REGISTRATION_ENABLED=true")
class SignUpTest extends IntegrationTest {

    @Test
    void createsAUserWhoCanLogIn() {
        Reply reply = register("new@example.test", "secret", ", \"role\": \"ADMIN\", \"id\": 99");
        assertThat(reply.status()).isEqualTo(201);
        assertThat(reply.text("role")).isEqualTo("USER");
        assertThat(reply.body().toString()).doesNotContain("bcrypt", "secret");
        assertThat(call("new@example.test", "secret", HttpMethod.GET, "/api/me", null).text("role"))
                .isEqualTo("USER");
        assertThat(count("category")).isEqualTo(21);
    }

    @Test
    void rejectsAnEmailInUse() {
        user("asha");
        assertThat(register("ASHA@example.test", "secret", "").status()).isEqualTo(409);
        assertThat(register("ASHA@example.test", "secret", "").text("code")).isEqualTo("EMAIL_TAKEN");
        assertThat(count("users")).isOne();
    }

    @Test
    void namesTheInvalidFields() {
        Reply reply = register("no email", "", "");
        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.body().get("errors").propertyNames()).containsExactlyInAnyOrder("email", "password");
        assertThat(register("new@example.test", "x".repeat(73), "").status()).isEqualTo(400);
        assertThat(count("users")).isZero();
    }

    private Reply register(String email, String password, String more) {
        return post(null, "/api/auth/register", "{\"email\": \"" + email + "\", \"password\": \"" + password
                + "\", \"displayName\": \"New\"" + more + "}");
    }
}
