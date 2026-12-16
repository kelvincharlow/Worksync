package com.eclectics.worksync.projects.dto;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public class StrictInstantDeserializer extends ValueDeserializer<Instant> {
    @Override
    public Instant deserialize(JsonParser parser, DeserializationContext context) {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            return (Instant) context.handleUnexpectedToken(Instant.class, parser);
        }
        try {
            return Instant.parse(parser.getString());
        } catch (DateTimeParseException invalid) {
            return context.reportInputMismatch(Instant.class, "Expected an ISO-8601 instant");
        }
    }

    @Override
    public Instant getNullValue(DeserializationContext context) {
        return context.reportInputMismatch(Instant.class, "Expected an ISO-8601 instant");
    }

    @Override
    public Instant getAbsentValue(DeserializationContext context) {
        return null;
    }
}
