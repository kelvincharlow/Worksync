package com.eclectics.worksync.projects.dto;
import com.eclectics.worksync.projects.entity.ProjectStatus;
import java.time.Instant;
import java.util.UUID;
/** Administrative metadata only; grants no participant access. */
public record AdminProjectResponse(UUID id,String name,ProjectStatus status,String ownerDisplayName,Instant createdAt,long membershipCount) {}
