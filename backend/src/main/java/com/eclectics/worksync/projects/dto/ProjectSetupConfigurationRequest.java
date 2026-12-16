package com.eclectics.worksync.projects.dto;

import com.eclectics.worksync.projects.entity.Project;
import com.eclectics.worksync.projects.entity.ProjectOptionalView;
import com.eclectics.worksync.projects.entity.ProjectWorkType;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.util.EnumSet;
import java.util.Set;
import tools.jackson.databind.JsonNode;

public class ProjectSetupConfigurationRequest {
    private Set<ProjectOptionalView> views;
    private Set<ProjectWorkType> workTypes;
    private boolean workTypesPresent;

    public void setViews(JsonNode node) {
        views = parse(node, ProjectOptionalView.class);
    }

    public void setWorkTypes(JsonNode node) {
        workTypesPresent = true;
        workTypes = parse(node, ProjectWorkType.class);
    }

    private static <E extends Enum<E>> Set<E> parse(JsonNode node, Class<E> type) {
        if (node == null || !node.isArray()) throw new IllegalArgumentException("Invalid feature collection");
        Set<E> result = EnumSet.noneOf(type);
        for (JsonNode value : node) {
            if (!value.isString() || !result.add(Enum.valueOf(type, value.asString()))) {
                throw new IllegalArgumentException("Invalid feature value");
            }
        }
        return result;
    }

    @JsonAnySetter
    public void rejectUnknownField(String field, Object value) {
        throw new IllegalArgumentException("Unsupported setup configuration field");
    }

    public void validate() {
        if (!workTypesPresent) throw new IllegalArgumentException("workTypes are required");
        Project.requireCoreWorkTypes(workTypes);
    }

    public Set<ProjectOptionalView> views() { return views; }
    public Set<ProjectWorkType> workTypes() { return workTypes; }
}
