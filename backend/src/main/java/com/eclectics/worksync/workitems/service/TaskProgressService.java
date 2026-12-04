package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.dto.TaskProgressResponse;
import com.eclectics.worksync.workitems.repository.TaskProgressRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
public class TaskProgressService {
    private final ProjectAccessService access;
    private final TaskProgressRepository repository;
    public TaskProgressService(ProjectAccessService access, TaskProgressRepository repository) {
        this.access = access;
        this.repository = repository;
    }
    public TaskProgressResponse get(UUID projectId, UUID actorId) {
        access.requireAction(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK);
        var counts = repository.countMainTasks(projectId);
        return new TaskProgressResponse(counts.getTotalTasks(), counts.getDoneTasks());
    }
}
