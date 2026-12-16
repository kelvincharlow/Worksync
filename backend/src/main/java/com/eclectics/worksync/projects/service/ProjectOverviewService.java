package com.eclectics.worksync.projects.service;

import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.ProjectRole;
import com.eclectics.worksync.projects.exception.*;
import com.eclectics.worksync.projects.repository.*;
import com.eclectics.worksync.workitems.service.WorkItemSummaryService;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ProjectOverviewService {
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final ProjectMilestoneRepository milestones;
    private final ProjectAccessService access;
    private final WorkItemSummaryService work;
    private final EntityManager entities;

    public ProjectOverviewService(ProjectRepository projects, ProjectMemberRepository members,
            ProjectMilestoneRepository milestones, ProjectAccessService access,
            WorkItemSummaryService work, EntityManager entities) {
        this.projects = projects; this.members = members; this.milestones = milestones;
        this.access = access; this.work = work; this.entities = entities;
    }

    public ProjectOverviewResponse get(UUID projectId, UUID actorId) {
        // Refresh even when a caller already has these entities managed in an outer transaction.
        var project = projects.findById(projectId).orElseThrow(ProjectNotFoundException::new);
        var membership = members.findByProjectIdAndUserId(projectId, actorId)
                .orElseThrow(ProjectNotFoundException::new);
        entities.refresh(project);
        entities.refresh(membership);
        ProjectMemberAccess participant;
        try { participant = access.getMemberAccess(projectId, actorId); }
        catch (ProjectAccessDeniedException hidden) { throw new ProjectNotFoundException(); }
        if (participant.role() == ProjectRole.VIEWER) throw new ProjectAccessDeniedException();
        if(project.getStatus()==com.eclectics.worksync.projects.entity.ProjectStatus.PENDING_SETUP
                ||project.getStatus()==com.eclectics.worksync.projects.entity.ProjectStatus.CANCELLED)
            throw new com.eclectics.worksync.projects.exception.ProjectNotActiveException();

        // Actor-authorized in-process M3 service, never a Work Items repository or entity.
        var summary = work.getProjectSummary(projectId, actorId);
        var configuration = ProjectConfigurationResponse.from(project);
        return new ProjectOverviewResponse(
                ProjectResponse.from(project, access.permissions(participant, configuration)),
                milestones.findByProjectIdOrderByDueDateAscIdAsc(projectId).stream().map(MilestoneResponse::from).toList(),
                summary);
    }
}
