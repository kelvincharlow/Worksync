package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.projects.authorization.*;
import com.eclectics.worksync.projects.dto.ProjectErrorResponse;
import com.eclectics.worksync.projects.exception.*;
import java.time.Instant;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes={ProjectPermissionAdministrationController.class,AdminAuthorizationController.class})
public class AuthorizationExceptionHandler {
    private ResponseEntity<ProjectErrorResponse> error(HttpStatus status,String code){return ResponseEntity.status(status).body(new ProjectErrorResponse(code,"Authorization request could not be completed",Instant.now()));}
    @ExceptionHandler(ProjectNotFoundException.class) public Object missing(){return error(HttpStatus.NOT_FOUND,"PROJECT_NOT_FOUND");}
    @ExceptionHandler(ProjectAccessDeniedException.class) public Object denied(){return error(HttpStatus.FORBIDDEN,"PROJECT_ACCESS_DENIED");}
    @ExceptionHandler(PolicyRevisionException.class) public Object stale(){return error(HttpStatus.PRECONDITION_FAILED,"POLICY_REVISION_CONFLICT");}
    @ExceptionHandler({PolicyConflictException.class,ProjectMembershipImpactException.class,ProjectArchivedException.class,ProjectNotActiveException.class,org.springframework.dao.DataIntegrityViolationException.class}) public Object conflict(){return error(HttpStatus.CONFLICT,"AUTHORIZATION_CONFLICT");}
    @ExceptionHandler({IllegalArgumentException.class,org.springframework.http.converter.HttpMessageNotReadableException.class,org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class}) public Object invalid(){return error(HttpStatus.BAD_REQUEST,"INVALID_AUTHORIZATION_REQUEST");}
}
