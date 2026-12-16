package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.projects.dto.ProjectErrorResponse;
import com.eclectics.worksync.projects.exception.*;
import jakarta.validation.ConstraintViolationException;
import java.time.Instant;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.*;

@RestControllerAdvice(assignableTypes={AdminProjectDirectoryController.class,AdminProjectOwnershipController.class,ProjectMembershipController.class,ProjectOverviewController.class,ProjectTeamController.class,ProjectDetailsController.class,ProjectPermissionController.class,ProjectOwnershipController.class,ProjectConfigurationController.class,ProjectMilestoneController.class,ProjectArchiveController.class,ProjectPreferenceController.class})
public class ProjectTeamExceptionHandler {
    @ExceptionHandler(ProjectMembershipImpactException.class)
    public ResponseEntity<ProjectErrorResponse> impact(){return error(HttpStatus.CONFLICT,"PROJECT_MEMBERSHIP_HAS_UNRESOLVED_WORK","Reassign unresolved work before changing membership");}
    @ExceptionHandler(ProjectNotFoundException.class)
    public ResponseEntity<ProjectErrorResponse> missing() { return error(HttpStatus.NOT_FOUND,"PROJECT_NOT_FOUND","Project not found"); }
    @ExceptionHandler(MilestoneNotFoundException.class)
    public ResponseEntity<ProjectErrorResponse> milestoneMissing(){return error(HttpStatus.NOT_FOUND,"MILESTONE_NOT_FOUND","Milestone not found");}
    @ExceptionHandler(MilestoneConflictException.class)
    public ResponseEntity<ProjectErrorResponse> milestoneConflict(){return error(HttpStatus.CONFLICT,"MILESTONE_CONFLICT","Milestone conflicts with its current status");}
    @ExceptionHandler(ProjectAccessDeniedException.class)
    public ResponseEntity<ProjectErrorResponse> denied() { return error(HttpStatus.FORBIDDEN,"PROJECT_ACCESS_DENIED","Project access denied"); }
    @ExceptionHandler(ProjectArchivedException.class)
    public ResponseEntity<ProjectErrorResponse> archived() { return error(HttpStatus.CONFLICT,"PROJECT_ARCHIVED","Project is archived"); }
    @ExceptionHandler(ProjectNotActiveException.class)
    public ResponseEntity<ProjectErrorResponse> inactive() { return error(HttpStatus.CONFLICT,"PROJECT_NOT_ACTIVE","Project is not active"); }
    @ExceptionHandler(ProjectOwnershipConflictException.class)
    public ResponseEntity<ProjectErrorResponse> ownershipConflict() { return error(HttpStatus.CONFLICT,"PROJECT_OWNERSHIP_CONFLICT","Ownership transfer conflicts with current eligibility"); }
    @ExceptionHandler({ProjectMembershipConflictException.class,DataIntegrityViolationException.class})
    public ResponseEntity<ProjectErrorResponse> conflict() { return error(HttpStatus.CONFLICT,"PROJECT_MEMBERSHIP_CONFLICT","Membership conflicts with current eligibility"); }
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class,
            HandlerMethodValidationException.class,MethodArgumentTypeMismatchException.class,
            ConstraintViolationException.class,IllegalArgumentException.class,InvalidProjectMembershipException.class})
    public ResponseEntity<ProjectErrorResponse> invalid() { return error(HttpStatus.BAD_REQUEST,"INVALID_PROJECT_REQUEST","Invalid project request"); }
    private ResponseEntity<ProjectErrorResponse> error(HttpStatus status,String code,String message) {
        return ResponseEntity.status(status).body(new ProjectErrorResponse(code,message,Instant.now()));
    }
}
