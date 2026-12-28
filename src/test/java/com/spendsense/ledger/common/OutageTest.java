package com.spendsense.ledger.common;

import com.spendsense.ledger.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** A database that stops answering. Shorter waits than in production keep the test fast. */
@TestPropertySource(properties = {
        "spring.datasource.hikari.data-source-properties.socketTimeout=1",
        "spring.datasource.hikari.connection-timeout=500",
        "spring.datasource.hikari.validation-timeout=250"})
@DirtiesContext
class OutageTest extends IntegrationTest {

    @Test
    void anOutageIsNeitherAWrongPasswordNorABug() throws Exception {
        TestUser asha = user("asha");
        assertThat(get(asha, "/api/me").status()).isEqualTo(200);

        var docker = POSTGRES.getDockerClient();
        docker.pauseContainerCmd(POSTGRES.getContainerId()).exec();
        try {
            for (int i = 0; i < 2; i++) {
                Reply reply = get(asha, "/api/me");
                assertThat(reply.status()).isEqualTo(503);
                assertThat(reply.text("code")).isEqualTo("SERVICE_UNAVAILABLE");
                assertThat(reply.raw().getHeader("Retry-After")).isEqualTo("10");
                assertThat(reply.raw().getHeader("WWW-Authenticate")).isNull();
            }
        } finally {
            docker.unpauseContainerCmd(POSTGRES.getContainerId()).exec();
        }

        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (get(asha, "/api/me").status() != 200) {
            assertThat(System.nanoTime()).as("still failing").isLessThan(deadline);
            Thread.sleep(100);
        }
    }

    /** The login needs the database first, so a failure after it is only reached this way. */
    @Test
    void anOutageAfterTheLoginGivesTheSameAnswer() {
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        var problem = new ApiExceptionHandler().unexpected(
                new org.springframework.dao.DataAccessResourceFailureException("private"),
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/me"), response);
        assertThat(problem.getStatus()).isEqualTo(503);
        assertThat(problem.getProperties()).containsEntry("code", ErrorCode.SERVICE_UNAVAILABLE);
        assertThat(problem.toString()).doesNotContain("private");
        assertThat(response.getHeader("Retry-After")).isEqualTo("10");
    }
}
