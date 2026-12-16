package com.eclectics.worksync.projects.authorization;

import java.util.UUID;
/** Trusted context from the owning module's project-scoped record lookup, never HTTP claims.
 * subjectUserId is the owner for OWN, or current assignee/designated actor for ASSIGNED.
 * Bug independence, feature eligibility and lifecycle transitions remain module checks.
 */
public record ProjectPermissionContext(UUID projectId, UUID subjectUserId) { }
