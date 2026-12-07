package com.eclectics.worksync.projects.dto;
import com.eclectics.worksync.projects.entity.ProjectStatus;
import java.time.Instant;
import java.util.UUID;
/** Internal database projection; never returned directly. */
public record AdminProjectRow(UUID id,String name,ProjectStatus status,UUID ownerUserId,Instant createdAt,long membershipCount) {}
