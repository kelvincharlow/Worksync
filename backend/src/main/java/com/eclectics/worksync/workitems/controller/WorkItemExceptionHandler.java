package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.projects.exception.ProjectArchivedException;
import com.eclectics.worksync.projects.exception.ProjectNotFoundException;
import com.eclectics.worksync.projects.exception.ProjectNotActiveException;
import com.eclectics.worksync.workitems.dto.WorkItemErrorResponse;
import com.eclectics.worksync.workitems.exception.InvalidAssigneeException;
import com.eclectics.worksync.workitems.exception.InvalidBugTransitionException;
import com.eclectics.worksync.workitems.exception.InvalidBugVerifierException;
import com.eclectics.worksync.workitems.exception.InvalidWorkItemRelationshipException;
import com.eclectics.worksync.workitems.exception.WorkItemNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = "com.eclectics.worksync.workitems.controller")
public class WorkItemExceptionHandler {
    @ExceptionHandler(com.eclectics.worksync.projects.exception.ProjectFeatureDisabledException.class)
    public ResponseEntity<WorkItemErrorResponse> disabled(){return ResponseEntity.status(HttpStatus.CONFLICT).body(new WorkItemErrorResponse("PROJECT_WORK_TYPE_DISABLED","New work of this type is disabled"));}


    @ExceptionHandler(WorkItemNotFoundException.class)
    public ResponseEntity<WorkItemErrorResponse> handleNotFound(
            WorkItemNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new WorkItemErrorResponse(
                        "WORK_ITEM_NOT_FOUND", ex.getMessage()));
    }

    @ExceptionHandler(ProjectAccessDeniedException.class)
    public ResponseEntity<WorkItemErrorResponse> handleAccessDenied(
            ProjectAccessDeniedException ex) {
        String message = ex.getMessage() != null 
                ? ex.getMessage() 
                : "Project access denied";
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new WorkItemErrorResponse("ACCESS_DENIED", message));
    }

    @ExceptionHandler(ProjectArchivedException.class)
    public ResponseEntity<WorkItemErrorResponse> handleArchived(
            ProjectArchivedException ex) {
        String message = ex.getMessage() != null 
                ? ex.getMessage() 
                : "Project is archived and cannot be modified";
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new WorkItemErrorResponse("PROJECT_ARCHIVED", message));
    }

    @ExceptionHandler(ProjectNotActiveException.class)
    public ResponseEntity<WorkItemErrorResponse> handleProjectNotActive(ProjectNotActiveException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new WorkItemErrorResponse("PROJECT_NOT_ACTIVE", ex.getMessage()));
    }

    @ExceptionHandler(ProjectNotFoundException.class)
    public ResponseEntity<WorkItemErrorResponse> handleProjectNotFound(
            ProjectNotFoundException ex) {
        String message = ex.getMessage() != null
                ? ex.getMessage()
                : "Project not found";
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new WorkItemErrorResponse("PROJECT_NOT_FOUND", message));
    }

    @ExceptionHandler(InvalidBugTransitionException.class)
    public ResponseEntity<WorkItemErrorResponse> handleInvalidBugTransition(
            InvalidBugTransitionException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new WorkItemErrorResponse(
                        "INVALID_BUG_TRANSITION", ex.getMessage()));
    }

    @ExceptionHandler(InvalidBugVerifierException.class)
    public ResponseEntity<WorkItemErrorResponse> handleInvalidBugVerifier(
            InvalidBugVerifierException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new WorkItemErrorResponse(
                        "INVALID_BUG_VERIFIER", ex.getMessage()));
    }

    @ExceptionHandler(InvalidAssigneeException.class)
    public ResponseEntity<WorkItemErrorResponse> handleInvalidAssignee(
            InvalidAssigneeException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new WorkItemErrorResponse(
                        "INVALID_ASSIGNEE", ex.getMessage()));
    }

    @ExceptionHandler(InvalidWorkItemRelationshipException.class)
    public ResponseEntity<WorkItemErrorResponse> handleInvalidRelationship(
            InvalidWorkItemRelationshipException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new WorkItemErrorResponse(
                        "INVALID_RELATIONSHIP", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<WorkItemErrorResponse> handleIllegalArgument(
            IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new WorkItemErrorResponse(
                        "INVALID_REQUEST", ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<WorkItemErrorResponse> handleValidation(
            MethodArgumentNotValidException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new WorkItemErrorResponse(
                        "INVALID_WORK_ITEM_REQUEST", 
                        "Validation failed for one or more fields."));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<WorkItemErrorResponse> handleMalformed(
            HttpMessageNotReadableException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new WorkItemErrorResponse(
                        "MALFORMED_REQUEST", 
                        "Request body is missing or unreadable."));
    }
}