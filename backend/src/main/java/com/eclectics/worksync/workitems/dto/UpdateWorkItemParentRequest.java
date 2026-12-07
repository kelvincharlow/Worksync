package com.eclectics.worksync.workitems.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.util.UUID;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/** Required presence, nullable value: explicit null detaches; omission is invalid. */
public class UpdateWorkItemParentRequest {
    private static final Pattern UUID_TEXT = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private boolean supplied;
    private UUID parentId;

    public void setParentId(JsonNode node) {
        if (supplied) throw new IllegalArgumentException("Duplicate parentId");
        supplied = true;
        parentId = node == null || node.isNull() ? null : canonicalUuid(node.isString() ? node.asString() : null);
    }
    @JsonAnySetter public void unknown(String key, Object value) { throw new IllegalArgumentException("Unsupported parent field"); }
    public UUID parentId() {
        if (!supplied) throw new IllegalArgumentException("parentId must be supplied; use null to clear it");
        return parentId;
    }
    public static UUID canonicalUuid(String value) {
        if (value == null || !UUID_TEXT.matcher(value).matches()) throw new IllegalArgumentException("Invalid UUID representation");
        return UUID.fromString(value);
    }
}
