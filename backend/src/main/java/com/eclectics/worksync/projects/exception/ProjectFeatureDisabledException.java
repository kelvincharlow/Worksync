package com.eclectics.worksync.projects.exception;
public class ProjectFeatureDisabledException extends RuntimeException {
    public ProjectFeatureDisabledException() { super("New work of this type is disabled for this project"); }
}
