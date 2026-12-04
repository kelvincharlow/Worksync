package com.eclectics.worksync.workitems.repository;

import com.eclectics.worksync.workitems.entity.WorkItem;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

@org.springframework.stereotype.Repository
public interface TaskProgressRepository extends org.springframework.data.repository.Repository<WorkItem, UUID> {
    interface Counts { long getTotalTasks(); long getDoneTasks(); }

    @Query(value = """
        SELECT count(*) AS "totalTasks",
               count(*) FILTER (WHERE task.status = 'DONE') AS "doneTasks"
        FROM work_items task
        WHERE task.project_id = :projectId AND task.type = 'TASK'
          AND NOT EXISTS (
              SELECT 1 FROM work_items parent
              WHERE parent.id = task.parent_id AND parent.project_id = task.project_id
                AND parent.type = 'TASK'
          )
        """, nativeQuery = true)
    Counts countMainTasks(@Param("projectId") UUID projectId);
}
