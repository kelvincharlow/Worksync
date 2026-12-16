package com.eclectics.worksync.projects.dto;

import com.eclectics.worksync.projects.entity.Project;
import com.eclectics.worksync.projects.entity.ProjectStatus;
import java.util.UUID;

/** Minimal governance result; contains no project brief or participant data. */
public record ProjectOwnershipResponse(UUID projectId, ProjectStatus status, UUID ownerUserId) {
    public static ProjectOwnershipResponse from(Project project) {
        return new ProjectOwnershipResponse(project.getId(), project.getStatus(), project.getOwnerUserId());
    }
}
