package com.eclectics.worksync.projects.dto;

import com.eclectics.worksync.projects.entity.ProjectMethodology;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Local create-request policy: omission defaults, explicit null never does. */
public class StrictProjectMethodologyDeserializer extends ValueDeserializer<ProjectMethodology> {
    @Override public ProjectMethodology deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.hasToken(JsonToken.VALUE_STRING)
                && ProjectMethodology.SIMPLE_TASKING.name().equals(parser.getString())) {
            return ProjectMethodology.SIMPLE_TASKING;
        }
        return context.reportInputMismatch(ProjectMethodology.class, "Unsupported project methodology");
    }
    @Override public ProjectMethodology getNullValue(DeserializationContext context) {
        return context.reportInputMismatch(ProjectMethodology.class, "Project methodology must not be null");
    }
    @Override public ProjectMethodology getAbsentValue(DeserializationContext context) {
        return ProjectMethodology.SIMPLE_TASKING;
    }
}
