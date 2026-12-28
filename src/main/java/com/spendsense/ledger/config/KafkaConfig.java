package com.spendsense.ledger.config;

import com.spendsense.ledger.common.DatabaseErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.converter.ConversionException;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.handler.invocation.MethodArgumentResolutionException;
import org.springframework.util.backoff.ExponentialBackOff;

/** Error handling. Consumer settings are in application.yml. */
@Configuration
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    /** Attempts after the first one, for errors other than an unavailable database. */
    private static final int RETRIES = 2;

    @Bean
    DefaultErrorHandler errorHandler(ConsumerRecordRecoverer recoverer, AppProperties properties) {
        ExponentialBackOff limited = backOff(properties.retry());
        limited.setMaxAttempts(RETRIES);
        ExponentialBackOff unlimited = backOff(properties.retry());

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, limited);
        handler.setBackOffFunction((record, exception) -> DatabaseErrors.isUnavailable(exception) ? unlimited : null);
        // These are not retried by default.
        handler.removeClassification(ConversionException.class);
        handler.removeClassification(MessageConversionException.class);
        handler.removeClassification(MethodArgumentResolutionException.class);
        handler.removeClassification(NoSuchMethodException.class);
        handler.removeClassification(ClassCastException.class);
        // The default log prints exception messages, which can hold stored values. Types are enough.
        handler.setLogLevel(KafkaException.Level.DEBUG);
        handler.setRetryListeners((record, exception, attempt) ->
                log.warn("event failed topic={} partition={} offset={} attempt={} error={}", record.topic(),
                        record.partition(), record.offset(), attempt, NestedExceptionUtils.getMostSpecificCause(exception).getClass().getSimpleName()));
        return handler;
    }

    private static ExponentialBackOff backOff(AppProperties.Retry retry) {
        ExponentialBackOff backOff = new ExponentialBackOff(retry.initialInterval().toMillis(), 2.0);
        backOff.setMaxInterval(retry.maxInterval().toMillis());
        return backOff;
    }
}
