package com.spendsense.ledger.config;

import com.spendsense.ledger.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;

class SecurityTest extends IntegrationTest {

    @Test
    void requiresLoginAndAnswersAsAProblem() {
        Reply reply = get(null, "/api/me");

        assertThat(reply.status()).isEqualTo(401);
        assertThat(reply.raw().getContentType()).isEqualTo("application/problem+json");
        assertThat(reply.body().get("status").asInt()).isEqualTo(401);
        assertThat(reply.text("instance")).isEqualTo("/api/me");
        assertThat(get(null, "/api/unknown").status()).isEqualTo(401);
    }

    @Test
    void rejectsAWrongPasswordAndAnUnknownEmail() {
        user("asha");
        assertThat(call("asha@example.test", "wrong", HttpMethod.GET, "/api/me", null).status()).isEqualTo(401);
        assertThat(call("nobody@example.test", PASSWORD, HttpMethod.GET, "/api/me", null).status()).isEqualTo(401);
    }

    @Test
    void ignoresTheCaseOfTheEmail() {
        user("asha");
        assertThat(call("Asha@Example.TEST", PASSWORD, HttpMethod.GET, "/api/me", null).status()).isEqualTo(200);
    }

    @Test
    void rejectsAnInactiveUser() {
        TestUser asha = user("asha");
        jdbc.sql("update users set active = false").update();
        assertThat(get(asha, "/api/me").status()).isEqualTo(401);
    }

    @Test
    void healthIsOpenAndHoldsNoDetails() {
        Reply reply = get(null, "/actuator/health");
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.text("status")).isEqualTo("UP");
        assertThat(reply.body().has("components")).isFalse();
    }

    @Test
    void takesTheUserFromTheLoginOnly() {
        TestUser asha = user("asha");
        TestUser bela = user("bela");
        assertThat(get(asha, "/api/me?userId=" + bela.id()).id()).isEqualTo(asha.id());
    }

    @Test
    void adminPathsNeedTheAdminRole() {
        Reply reply = get(user("asha"), "/api/admin/users");
        assertThat(reply.status()).isEqualTo(403);
        assertThat(reply.raw().getContentType()).isEqualTo("application/problem+json");
    }

    @Test
    void unknownPathsAreNotFoundAfterLogin() {
        assertThat(get(user("asha"), "/api/unknown").status()).isEqualTo(404);
    }

    @Test
    void allowsOnlyTheConfiguredOrigin() throws Exception {
        MockHttpServletResponse allowed = preflight(ORIGIN);
        assertThat(allowed.getStatus()).isEqualTo(200);
        assertThat(allowed.getHeader("Access-Control-Allow-Origin")).isEqualTo(ORIGIN);

        MockHttpServletResponse other = preflight("https://other.example.test");
        assertThat(other.getStatus()).isEqualTo(403);
        assertThat(other.getHeader("Access-Control-Allow-Origin")).isNull();
    }

    @Test
    void allowsNoOriginWhenNoneIsConfigured() {
        var cors = new SecurityConfig().corsConfigurationSource(new AppProperties(null, "", null, null))
                .getCorsConfiguration(new MockHttpServletRequest("GET", "/api/me"));
        assertThat(cors).isNotNull();
        assertThat(cors.checkOrigin(ORIGIN)).isNull();
    }

    @Test
    void signUpIsOffByDefault() {
        String body = "{\"email\": \"new@example.test\", \"password\": \"secret\", \"displayName\": \"New\"}";
        assertThat(post(null, "/api/auth/register", body).status()).isEqualTo(404);
        assertThat(post(null, "/api/auth/register", "{}").status()).isEqualTo(404);
        assertThat(count("users")).isZero();
    }

    @Test
    void everyAdminEndpointIsForbiddenForUsers() {
        TestUser asha = user("asha");
        assertThat(get(asha, "/api/admin/users").status()).isEqualTo(403);
        assertThat(patch(asha, "/api/admin/users/" + asha.id(), "{\"active\": false}").status()).isEqualTo(403);
        assertThat(get(asha, "/api/admin/mailboxes").status()).isEqualTo(403);
        assertThat(post(asha, "/api/admin/mailboxes", "{\"userId\": 1, \"mailboxId\": \"m\"}").status())
                .isEqualTo(403);
        assertThat(delete(asha, "/api/admin/mailboxes/1").status()).isEqualTo(403);
        assertThat(get(asha, "/api/admin/ingestion-failures").status()).isEqualTo(403);
        assertThat(delete(asha, "/api/admin/ingestion-failures/1").status()).isEqualTo(403);
        assertThat(post(asha, "/api/admin/ingestion-failures/1/retry", null).status()).isEqualTo(403);
        assertThat(count("mailbox")).isOne();
    }

    @Test
    void everyEndpointNeedsLogin() {
        for (String path : new String[]{"/api/transactions", "/api/transactions/1", "/api/friends",
                "/api/friends/1/history", "/api/accounts", "/api/categories", "/api/statements",
                "/api/summary?month=2026-12", "/api/admin/users", "/api/admin/mailboxes",
                "/api/admin/ingestion-failures"}) {
            assertThat(get(null, path).status()).as(path).isEqualTo(401);
        }
        assertThat(post(null, "/api/transactions", "{}").status()).isEqualTo(401);
        assertThat(patch(null, "/api/transactions/1", "{}").status()).isEqualTo(401);
        assertThat(delete(null, "/api/transactions/1").status()).isEqualTo(401);
        assertThat(put(null, "/api/transactions/1/splits", "[]").status()).isEqualTo(401);
        assertThat(post(null, "/api/friends", "{}").status()).isEqualTo(401);
        assertThat(patch(null, "/api/friends/1", "{}").status()).isEqualTo(401);
        assertThat(post(null, "/api/settlements", "{}").status()).isEqualTo(401);
        assertThat(delete(null, "/api/settlements/1").status()).isEqualTo(401);
        assertThat(patch(null, "/api/accounts/1", "{}").status()).isEqualTo(401);
        assertThat(post(null, "/api/categories", "{}").status()).isEqualTo(401);
        assertThat(patch(null, "/api/categories/1", "{}").status()).isEqualTo(401);
        assertThat(delete(null, "/api/me").status()).isEqualTo(401);
        assertThat(put(null, "/api/me/password", "{}").status()).isEqualTo(401);
        assertThat(post(null, "/api/admin/ingestion-failures/1/retry", null).status()).isEqualTo(401);
    }

    @Test
    void anAdminCanDeactivateAndReactivateAUser() {
        TestUser admin = admin("admin");
        TestUser asha = user("asha");
        Reply list = get(admin, "/api/admin/users");
        assertThat(list.content()).hasSize(2);
        assertThat(list.body().toString()).doesNotContain("bcrypt", "assword");

        assertThat(patch(admin, "/api/admin/users/" + asha.id(), "{\"active\": false}").body().get("active")
                .asBoolean()).isFalse();
        assertThat(get(asha, "/api/me").status()).isEqualTo(401);
        assertThat(patch(admin, "/api/admin/users/" + asha.id(), "{\"active\": true}").status()).isEqualTo(200);
        assertThat(get(asha, "/api/me").status()).isEqualTo(200);
        assertThat(patch(admin, "/api/admin/users/999", "{\"active\": true}").status()).isEqualTo(404);
        assertThat(patch(admin, "/api/admin/users/" + asha.id(), "{}").status()).isEqualTo(400);
    }

    private MockHttpServletResponse preflight(String origin) throws Exception {
        return mvc.perform(options("/api/me").header("Origin", origin)
                .header("Access-Control-Request-Method", "PATCH")
                .header("Access-Control-Request-Headers", "authorization")).andReturn().getResponse();
    }
}
