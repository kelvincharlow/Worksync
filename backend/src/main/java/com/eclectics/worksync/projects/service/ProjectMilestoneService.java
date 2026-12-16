package com.eclectics.worksync.projects.service;
import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.*;
import com.eclectics.worksync.projects.exception.*;
import com.eclectics.worksync.projects.repository.*;
import com.eclectics.worksync.users.service.UserDirectoryService;
import com.eclectics.worksync.users.exception.UserNotFoundException;
import jakarta.persistence.EntityManager;
import jakarta.validation.*;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service @Transactional(readOnly=true)
public class ProjectMilestoneService {
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final ProjectMilestoneRepository milestones;
    private final ProjectAccessService access;
    private final UserDirectoryService users;
    private final EntityManager em;
    private final Validator validator;
    public ProjectMilestoneService(ProjectRepository projects,ProjectMemberRepository members,ProjectMilestoneRepository milestones,
            ProjectAccessService access,UserDirectoryService users,EntityManager em,Validator validator){
        this.projects=projects;this.members=members;this.milestones=milestones;this.access=access;this.users=users;this.em=em;this.validator=validator;
    }
    private ProjectMemberAccess participant(UUID id,UUID actor){
        var member=members.findByProjectIdAndUserId(id,actor).orElseThrow(ProjectNotFoundException::new);
        em.refresh(member);
        try{return access.getMemberAccess(id,actor);}catch(ProjectAccessDeniedException hidden){throw new ProjectNotFoundException();}
    }
    public Object list(UUID id,UUID actor,int page,int size){
        if(page<0||size<1||size>100||(long)page*size>Integer.MAX_VALUE)throw new IllegalArgumentException("Invalid pagination");
        var member=participant(id,actor);
        if(member.role()==ProjectRole.VIEWER)return ClientMilestonePageResponse.unpublished(page,size);
        access.requireAction(id,actor,ProjectAction.VIEW_PROJECT_MILESTONES);
        return MilestonePageResponse.from(milestones.findByProjectId(id,PageRequest.of(page,size,Sort.by("dueDate","id"))).map(MilestoneResponse::from));
    }
    /** Must run inside the outer READ_COMMITTED mutation. Never enter holding Projects locks ahead of Users locks. */
    private void requireManager(UUID id,UUID actor,ProjectAction action){
        try{users.lockActiveActorForMembershipWrite(actor);}catch(UserNotFoundException inactive){throw new ProjectAccessDeniedException();}
        var project=projects.lockById(id).orElseThrow(ProjectNotFoundException::new);em.refresh(project);
        participant(id,actor);access.requireAction(id,actor,action);
        if(project.getStatus()==ProjectStatus.ARCHIVED)throw new ProjectArchivedException();
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public MilestoneResponse create(UUID id,UUID actor,CreateMilestoneRequest request){
        Objects.requireNonNull(request);var violations=validator.validate(request);
        if(!violations.isEmpty())throw new ConstraintViolationException(violations);
        requireManager(id,actor,ProjectAction.CREATE_PROJECT_MILESTONE);
        return MilestoneResponse.from(milestones.saveAndFlush(new ProjectMilestone(id,request.title(),request.dueDate())));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public MilestoneResponse update(UUID id,UUID milestoneId,UUID actor,UpdateMilestoneRequest request){
        Objects.requireNonNull(request);request.validate();requireManager(id,actor,ProjectAction.UPDATE_PROJECT_MILESTONE);
        var milestone=milestones.lockByProjectAndId(id,milestoneId).orElseThrow(MilestoneNotFoundException::new);em.refresh(milestone);
        milestone.update(request.hasTitle()?request.title():milestone.getTitle(),request.hasDueDate()?request.dueDate():milestone.getDueDate(),
                request.hasStatus()?request.status():milestone.getStatus());
        return MilestoneResponse.from(milestones.saveAndFlush(milestone));
    }
}
