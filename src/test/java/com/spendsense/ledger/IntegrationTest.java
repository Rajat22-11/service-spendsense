package com.spendsense.ledger;

import com.spendsense.ledger.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** The whole application on a real Postgres that all test classes share. Each test starts with an empty database. */
@SpringBootTest(properties = {
        "KAFKA_LISTENER_ENABLED=false",
        "app.cors-origin=" + IntegrationTest.ORIGIN,
        "app.owner.email=owner@example.test",
        "app.owner.password-hash=" + IntegrationTest.HASH})
@AutoConfigureMockMvc
public abstract class IntegrationTest {

    protected static final String ORIGIN = "https://ui.example.test";
    protected static final String PASSWORD = "correct horse";
    /** Of {@link #PASSWORD}, at the lowest cost to keep the tests fast. */
    protected static final String HASH = "{bcrypt}$2a$04$D6AVFTJytLfH9ab9/7u8GOo4uMG43j32BI5YsHownn2ceVoWH41qi";

    @ServiceConnection
    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:15-alpine");

    static {
        POSTGRES.start();
    }

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected JdbcClient jdbc;
    @Autowired
    protected JsonMapper json;
    @Autowired
    protected UserService users;

    public record TestUser(Long id, String email) {
    }

    public record Reply(int status, JsonNode body, MockHttpServletResponse raw) {
        public String text(String field) {
            return body.get(field).asString();
        }

        public long id() {
            return body.get("id").asLong();
        }

        /** The items of a page. */
        public JsonNode content() {
            return body.get("content");
        }
    }

    @BeforeEach
    void emptyDatabase() {
        jdbc.sql("truncate users, ingestion_failure restart identity cascade").update();
    }

    /** A user with password {@link #PASSWORD} and a mailbox named like the user. */
    protected TestUser user(String name) {
        String email = name + "@example.test";
        Long id = users.create(email, PASSWORD, name).getId();
        jdbc.sql("update users set password_hash = ? where id = ?").params(HASH, id).update();
        jdbc.sql("insert into mailbox (user_id, mailbox_id) values (?, ?)").params(id, name).update();
        return new TestUser(id, email);
    }

    protected TestUser admin(String name) {
        TestUser admin = user(name);
        jdbc.sql("update users set role = 'ADMIN' where id = ?").param(admin.id()).update();
        return admin;
    }

    protected Reply get(TestUser user, String path) {
        return call(user, HttpMethod.GET, path, null);
    }

    protected Reply post(TestUser user, String path, String body) {
        return call(user, HttpMethod.POST, path, body);
    }

    protected Reply put(TestUser user, String path, String body) {
        return call(user, HttpMethod.PUT, path, body);
    }

    protected Reply patch(TestUser user, String path, String body) {
        return call(user, HttpMethod.PATCH, path, body);
    }

    protected Reply delete(TestUser user, String path) {
        return call(user, HttpMethod.DELETE, path, null);
    }

    protected Reply call(TestUser user, HttpMethod method, String path, String body) {
        return call(user == null ? null : user.email(), PASSWORD, method, path, body);
    }

    protected Reply call(String email, String password, HttpMethod method, String path, String body) {
        try {
            var request = request(method, path);
            if (email != null) {
                request.with(httpBasic(email, password));
            }
            if (body != null) {
                request.contentType(MediaType.APPLICATION_JSON).content(body);
            }
            MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
            String content = response.getContentAsString(StandardCharsets.UTF_8);
            return new Reply(response.getStatus(), content.isEmpty() ? null : json.readTree(content), response);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    protected long count(String table) {
        return jdbc.sql("select count(*) from " + table).query(Long.class).single();
    }
}
