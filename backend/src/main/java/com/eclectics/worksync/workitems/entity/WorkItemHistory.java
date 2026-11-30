package com.eclectics.worksync.workitems.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "work_item_history")
public class WorkItemHistory {

    @Id
    private UUID id;

    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "work_item_id", nullable = false)
    private UUID workItemId;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Column(nullable = false, length = 64)
    private String action;

    @Column(name = "old_value", length = 128)
    private String oldValue;

    @Column(name = "new_value", length = 128)
    private String newValue;

    @Column(columnDefinition = "TEXT")
    private String details;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public WorkItemHistory() {}

    public WorkItemHistory(
            UUID id,
            UUID projectId,
            UUID workItemId,
            UUID actorId,
            String action,
            String oldValue,
            String newValue,
            String details) {
        this.id = id != null ? id : UUID.randomUUID();
        this.projectId = Objects.requireNonNull(projectId, "Project ID is required");
        this.workItemId = Objects.requireNonNull(workItemId, "Work item ID is required");
        this.actorId = Objects.requireNonNull(actorId, "Actor ID is required");
        if (action == null || action.isBlank()) {
            throw new IllegalArgumentException("Action is required");
        }
        this.action = action.trim();
        this.oldValue = oldValue;
        this.newValue = newValue;
        this.details = details;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getProjectId() { return projectId; }
    public UUID getWorkItemId() { return workItemId; }
    public UUID getActorId() { return actorId; }
    public String getAction() { return action; }
    public String getOldValue() { return oldValue; }
    public String getNewValue() { return newValue; }
    public String getDetails() { return details; }
    public Instant getCreatedAt() { return createdAt; }
}
