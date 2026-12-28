package com.spendsense.ledger.ingest;

import com.spendsense.ledger.IntegrationTest;
import com.spendsense.ledger.LedgerApplication;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Callable;

import static com.spendsense.ledger.ingest.TestEvents.TOPIC;
import static com.spendsense.ledger.ingest.TestEvents.debit;
import static com.spendsense.ledger.ingest.TestEvents.set;
import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.listener.auto-startup=true",
        "app.retry.initial-interval=100ms",
        "app.retry.max-interval=500ms",
        // A connection used moments ago is not checked, so a frozen database shows as a read timeout.
        "spring.datasource.hikari.data-source-properties.socketTimeout=1",
        "spring.datasource.hikari.connection-timeout=500",
        "spring.datasource.hikari.validation-timeout=250"})
@EmbeddedKafka(partitions = 1, topics = {TOPIC, KafkaIngestTest.FIRST_START})
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
class KafkaIngestTest extends IntegrationTest {

    static final String FIRST_START = "first-start";
    private static final String GROUP = "spendsense-ledger";

    @Value("${spring.embedded.kafka.brokers}")
    private String brokers;
    @Autowired
    private KafkaListenerEndpointRegistry listeners;

    /** No test may leave a name, VPA, digits, a payload or an email in the log. */
    @AfterEach
    void logsHoldNoPrivateData(CapturedOutput output) {
        assertThat(output.getAll()).doesNotContain("SAMPLE STORE", "sample@okbank", "is debited",
                "400000000001", "private-key", "asha@example", "owner@example", "bcrypt", PASSWORD)
                // Whole digits only: a port of the embedded broker can contain them.
                .doesNotContainPattern("\\b5678\\b");
    }

    @Test
    void storesAnEventAndCommits() throws Exception {
        user("asha");
        send(TOPIC, debit("asha", "private-key-1"));
        await(() -> count("txn") == 1);
        awaitCommitted();
    }

    @Test
    void aBadRecordDoesNotBlockTheNext() throws Exception {
        user("asha");
        send(TOPIC, "{\"dedupeKey\": \"private-key-2\", not json");
        send(TOPIC, null);
        send(TOPIC, set(debit("asha", "private-key-2"), "transaction.amount", "-1"));
        send(TOPIC, debit("asha", "private-key-3"));
        await(() -> count("txn") == 1);
        awaitCommitted();
        assertThat(count("ingestion_failure")).isEqualTo(3);
    }

    @Test
    void savesAnEventThatAlwaysFailsAfterThreeAttempts(CapturedOutput output) throws Exception {
        user("asha");
        // Postgres rejects a NUL character in any column.
        send(TOPIC, set(debit("asha", "private-key-4"), "source.matchedText", "a\0b"));
        send(TOPIC, debit("asha", "private-key-5"));
        await(() -> count("txn") == 1);
        awaitCommitted();
        assertThat(jdbc.sql("select reason || '/' || mailbox_id from ingestion_failure").query(String.class).list())
                .containsExactly("UNEXPECTED_ERROR/asha");
        assertThat(output.getAll()).contains("attempt=3").doesNotContain("attempt=4");
    }

    @Test
    void aViolatedConstraintKeepsTheRowOutOfTheLog(CapturedOutput output) throws Exception {
        user("asha");
        jdbc.sql("alter table txn add constraint test_only check (counterparty_name <> 'SAMPLE STORE')").update();
        try {
            send(TOPIC, debit("asha", "private-key-9"));
            await(() -> count("ingestion_failure") == 1);
            awaitCommitted();
            TestUser asha = new TestUser(null, "asha@example.test");
            assertThat(post(asha, "/api/categories", "{\"name\": \"Travel\", \"kind\": \"EXPENSE\"}").status())
                    .isEqualTo(409);
            assertThat(call(asha.email(), "wrong", HttpMethod.GET, "/api/me", null).status()).isEqualTo(401);
        } finally {
            jdbc.sql("alter table txn drop constraint test_only").update();
        }
        assertThat(output.getAll()).contains("attempt=3").doesNotContain("Failing row", "Travel");
    }

    @Test
    void losesNothingWhileTheDatabaseIsUnavailable(CapturedOutput output) throws Exception {
        user("asha");
        var docker = POSTGRES.getDockerClient();
        docker.pauseContainerCmd(POSTGRES.getContainerId()).exec();
        try {
            send(TOPIC, debit("asha", "private-key-6"));
            await(() -> output.getAll().contains("attempt=5"));
            assertThat(isCommitted()).isFalse();
        } finally {
            docker.unpauseContainerCmd(POSTGRES.getContainerId()).exec();
        }
        await(() -> count("txn") == 1);
        awaitCommitted();
        assertThat(count("ingestion_failure")).isZero();
    }

    @Test
    void replayingTheTopicAddsNothing(CapturedOutput output) throws Exception {
        user("asha");
        send(TOPIC, debit("asha", "private-key-7"));
        send(TOPIC, TestEvents.statement("asha", "2026-11"));
        send(TOPIC, debit("asha", "private-key-7"));
        await(() -> count("card_statement") == 1);
        awaitCommitted();
        assertThat(count("txn")).isOne();
        assertThat(count("account")).isOne();
        assertThat(output.getAll()).containsPattern(
                "event outcome=STORED type=TRANSACTION topic=" + TOPIC + " partition=0 offset=\\d+")
                .contains("event outcome=STORED type=CARD_STATEMENT", "event outcome=DUPLICATE type=TRANSACTION");
    }

    @Test
    void theOwnerExistsBeforeTheFirstEventIsRead() throws Exception {
        send(FIRST_START, debit("primary", "private-key-8"));
        try (var first = new SpringApplicationBuilder(LedgerApplication.class).run(
                "--server.port=0", "--app.topic=" + FIRST_START, "--spring.kafka.consumer.group-id=first-start",
                "--spring.kafka.bootstrap-servers=" + brokers, "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--app.owner.email=owner@example.test", "--app.owner.password-hash=" + HASH)) {
            await(() -> count("txn") == 1);
        }
        assertThat(count("ingestion_failure")).isZero();
    }

    @Test
    void theSwitchControlsTheListener() {
        var container = listeners.getListenerContainer("ledger");
        assertThat(container.isAutoStartup()).isTrue();
        assertThat(container.getGroupId()).isEqualTo(GROUP);
    }

    private void send(String topic, Object payload) throws Exception {
        try (var producer = new KafkaProducer<>(Map.<String, Object>of("bootstrap.servers", brokers),
                new StringSerializer(), new StringSerializer())) {
            producer.send(new ProducerRecord<>(topic, "HDFC|BANK_ACCOUNT|5678",
                    payload == null ? null : payload.toString())).get();
        }
    }

    private void awaitCommitted() throws Exception {
        await(this::isCommitted);
    }

    private boolean isCommitted() throws Exception {
        TopicPartition partition = new TopicPartition(TOPIC, 0);
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, brokers))) {
            var committed = admin.listConsumerGroupOffsets(GROUP).partitionsToOffsetAndMetadata().get().get(partition);
            long end = admin.listOffsets(Map.of(partition, OffsetSpec.latest())).partitionResult(partition).get()
                    .offset();
            return committed != null && committed.offset() == end;
        }
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.call()) {
            assertThat(System.nanoTime()).as("timed out").isLessThan(deadline);
            Thread.sleep(100);
        }
    }
}
