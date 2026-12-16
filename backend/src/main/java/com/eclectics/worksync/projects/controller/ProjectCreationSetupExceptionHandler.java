package com.eclectics.worksync.projects.controller;

import com.eclectics.worksync.projects.dto.ProjectErrorResponse;
import com.eclectics.worksync.projects.exception.ProjectCreationSetupException;
import jakarta.validation.ConstraintViolationException;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.converter.HttpMessageNotReadableException;

@RestControllerAdvice(assignableTypes = {ProjectController.class, AdminProjectCreationAuthorizationController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ProjectCreationSetupExceptionHandler {
    @ExceptionHandler(ProjectCreationSetupException.class)
    public ResponseEntity<ProjectErrorResponse> setup(ProjectCreationSetupException exception) {
        return error(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            ConstraintViolationException.class, IllegalArgumentException.class})
    public ResponseEntity<ProjectErrorResponse> invalid(HttpServletRequest request) {
        String path = request.getRequestURI();
        String code = path.equals("/api/v1/projects") ? "INVALID_PROJECT_REQUEST"
                : path.contains("project-creation-authorizations")
                        ? "INVALID_CREATION_AUTHORIZATION_REQUEST" : "INVALID_SETUP_REQUEST";
        String message = code.equals("INVALID_PROJECT_REQUEST") ? "Invalid project request"
                : "Invalid project setup request";
        return error(HttpStatus.BAD_REQUEST, code, message);
    }

    private static ResponseEntity<ProjectErrorResponse> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ProjectErrorResponse(code, message, Instant.now()));
    }
}
