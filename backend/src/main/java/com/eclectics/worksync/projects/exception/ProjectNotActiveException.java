package com.eclectics.worksync.projects.exception;

public class ProjectNotActiveException extends RuntimeException {
    public ProjectNotActiveException() {
        super("Project is not active");
    }
}
