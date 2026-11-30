package com.eclectics.worksync.workitems.repository;

import com.eclectics.worksync.workitems.entity.WorkItemHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface WorkItemHistoryRepository extends JpaRepository<WorkItemHistory, UUID> {

    List<WorkItemHistory> findAllByProjectIdAndWorkItemIdOrderByCreatedAtAsc(
            UUID projectId, UUID workItemId);
}
