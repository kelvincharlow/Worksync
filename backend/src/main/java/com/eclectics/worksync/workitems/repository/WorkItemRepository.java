package com.eclectics.worksync.workitems.repository;

import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkItemRepository extends JpaRepository<WorkItem, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<WorkItem> {

    // Single item project-scoped access
    Optional<WorkItem> findByIdAndProjectId(UUID id, UUID projectId);

    boolean existsByIdAndProjectId(UUID id, UUID projectId);

    // Unbounded queries for summaries and small lists
    List<WorkItem> findAllByProjectId(UUID projectId);

    List<WorkItem> findAllByProjectIdAndType(UUID projectId, WorkItemType type);

    List<WorkItem> findAllByProjectIdAndStatus(UUID projectId, WorkItemStatus status);

    List<WorkItem> findAllByProjectIdAndAssigneeId(UUID projectId, UUID assigneeId);

    // Hierarchy queries (guaranteed within the same project)
    List<WorkItem> findAllByProjectIdAndParentId(UUID projectId, UUID parentId);

    List<WorkItem> findAllByProjectIdAndParentIdIsNull(UUID projectId);

    boolean existsByProjectIdAndParentId(UUID projectId, UUID parentId);

    // Paginated queries for large project backlogs and boards
    Page<WorkItem> findAllByProjectId(UUID projectId, Pageable pageable);

    Page<WorkItem> findAllByProjectIdAndType(
            UUID projectId, WorkItemType type, Pageable pageable);

    Page<WorkItem> findAllByProjectIdAndStatus(
            UUID projectId, WorkItemStatus status, Pageable pageable);

    // Combined status and type filter with pagination
    Page<WorkItem> findAllByProjectIdAndStatusAndType(
            UUID projectId, 
            WorkItemStatus status, 
            WorkItemType type, 
            Pageable pageable
    );

    // Aggregation counts
    long countByProjectId(UUID projectId);

    long countByProjectIdAndStatus(UUID projectId, WorkItemStatus status);

    long countByProjectIdAndType(UUID projectId, WorkItemType type);
    // M3-owned scalar query; historical creator/reporter/verification/history references are preserved.
    @org.springframework.data.jpa.repository.Query(value="""
        SELECT count(*) FROM work_items w LEFT JOIN bug_details b ON b.work_item_id=w.id
        WHERE w.project_id=:project AND (
          (w.type='TASK' AND w.status<>'DONE' AND w.assignee_id=:userId AND :tasks=false)
          OR (w.type IN ('EPIC','STORY') AND w.status<>'DONE' AND w.assignee_id=:userId AND :structures=false)
          OR (w.type='BUG' AND w.status<>'CLOSED' AND (
             ((w.assignee_id=:userId OR b.fixer_id=:userId) AND :tasks=false)
             OR (b.verifier_id=:userId AND :internal=false))))
        """,nativeQuery=true)
    long countBlockingMembershipReferences(@org.springframework.data.repository.query.Param("project") UUID project,
            @org.springframework.data.repository.query.Param("userId") UUID user,
            @org.springframework.data.repository.query.Param("internal") boolean internal,
            @org.springframework.data.repository.query.Param("tasks") boolean tasks,
            @org.springframework.data.repository.query.Param("structures") boolean structures);
}