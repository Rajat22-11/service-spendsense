package com.spendsense.ledger.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

import java.math.BigDecimal;

@Configuration
public class JsonConfig {

    /** Every BigDecimal in the API is money: a string with 2 decimals, so that no client reads it as a float. */
    @Bean
    JacksonModule moneyModule() {
        return new SimpleModule("money").addSerializer(BigDecimal.class, new ValueSerializer<>() {
            @Override
            public void serialize(BigDecimal value, JsonGenerator json, SerializationContext context) {
                json.writeString(value.setScale(2).toPlainString());
            }
        });
    }
}
