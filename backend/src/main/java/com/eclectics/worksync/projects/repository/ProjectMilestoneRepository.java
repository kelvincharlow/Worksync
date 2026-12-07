package com.eclectics.worksync.projects.repository;
import com.eclectics.worksync.projects.entity.ProjectMilestone;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
public interface ProjectMilestoneRepository extends JpaRepository<ProjectMilestone,UUID> {
    List<ProjectMilestone> findByProjectIdOrderByDueDateAscIdAsc(UUID projectId);
    Page<ProjectMilestone> findByProjectId(UUID projectId,Pageable page);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from ProjectMilestone m where m.projectId=:projectId and m.id=:id")
    Optional<ProjectMilestone> lockByProjectAndId(@Param("projectId") UUID projectId,@Param("id") UUID id);
}
