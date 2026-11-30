package com.eclectics.worksync.workitems.repository;

import com.eclectics.worksync.workitems.entity.WorkItemLink;
import com.eclectics.worksync.workitems.entity.WorkItemLinkType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkItemLinkRepository extends JpaRepository<WorkItemLink, UUID> {

    // Project-scoped lookup by ID
    Optional<WorkItemLink> findByIdAndProjectId(UUID id, UUID projectId);

    // Find all links for an item where it is either the source or the target
    List<WorkItemLink> findAllByProjectIdAndSourceId(UUID projectId, UUID sourceId);

    List<WorkItemLink> findAllByProjectIdAndTargetId(UUID projectId, UUID targetId);

    // Duplicate link prevention
    boolean existsByProjectIdAndSourceIdAndTargetIdAndLinkType(
            UUID projectId, 
            UUID sourceId, 
            UUID targetId, 
            WorkItemLinkType linkType
    );

    // Delete a specific link scoped to project
    void deleteByIdAndProjectId(UUID id, UUID projectId);
}