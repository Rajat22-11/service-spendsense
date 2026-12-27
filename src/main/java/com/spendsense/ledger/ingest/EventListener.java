package com.spendsense.ledger.ingest;

import com.spendsense.ledger.ingest.EventImporter.Position;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.stereotype.Component;

/** Returning normally lets the offset be committed. */
@Component
public class EventListener implements ConsumerRecordRecoverer {

    private final EventImporter importer;

    public EventListener(EventImporter importer) {
        this.importer = importer;
    }

    @KafkaListener(id = "ledger", idIsGroup = false, topics = "${app.topic}")
    void onRecord(ConsumerRecord<String, String> record) {
        importer.importRecord(record.value(), position(record));
    }

    /** Called when every attempt has failed. */
    @Override
    public void accept(ConsumerRecord<?, ?> record, Exception exception) {
        Throwable root = exception;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        importer.saveFailure((String) record.value(), position(record), FailureReason.UNEXPECTED_ERROR,
                root.getClass().getSimpleName());
    }

    private static Position position(ConsumerRecord<?, ?> record) {
        return new Position(record.topic(), record.partition(), record.offset());
    }
}
