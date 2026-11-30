package com.eclectics.worksync.projects.exception;
public class MilestoneConflictException extends RuntimeException {
    public MilestoneConflictException(){super("Milestone conflicts with its current status");}
}
