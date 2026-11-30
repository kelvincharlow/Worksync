package com.eclectics.worksync.projects.entity;
import com.eclectics.worksync.projects.exception.MilestoneConflictException;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
@Entity @Table(name="project_milestones")
public class ProjectMilestone {
    @Id @GeneratedValue(strategy=GenerationType.UUID) private UUID id;
    @Column(name="project_id",nullable=false,updatable=false) private UUID projectId;
    @Column(nullable=false,length=200) private String title;
    @Column(name="due_date",nullable=false) private LocalDate dueDate;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16) private MilestoneStatus status=MilestoneStatus.PLANNED;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    @Column(name="updated_at",nullable=false) private Instant updatedAt;
    protected ProjectMilestone(){}
    public ProjectMilestone(UUID projectId,String title,LocalDate dueDate){
        this.projectId=Objects.requireNonNull(projectId);validate(title,dueDate);this.title=title;this.dueDate=dueDate;
    }
    private static void validate(String title,LocalDate dueDate){
        if(title==null||title.isBlank()||title.length()>200||dueDate==null||dueDate.getYear()<1||dueDate.getYear()>9999)
            throw new IllegalArgumentException("Invalid milestone");
    }
    /** Validate the complete resulting state before changing anything. ACHIEVED is terminal. */
    public void update(String title,LocalDate dueDate,MilestoneStatus status){
        validate(title,dueDate);Objects.requireNonNull(status);
        if(this.status==MilestoneStatus.ACHIEVED && (!this.title.equals(title)||!this.dueDate.equals(dueDate)||status!=this.status))
            throw new MilestoneConflictException();
        this.title=title;this.dueDate=dueDate;this.status=status;
    }
    @PrePersist private void insertTimestamps(){createdAt=updatedAt=Instant.now();}
    @PreUpdate private void updateTimestamp(){updatedAt=Instant.now();}
    public UUID getId(){return id;} public UUID getProjectId(){return projectId;}
    public String getTitle(){return title;} public LocalDate getDueDate(){return dueDate;}
    public MilestoneStatus getStatus(){return status;}
    public Instant getCreatedAt(){return createdAt;} public Instant getUpdatedAt(){return updatedAt;}
}
