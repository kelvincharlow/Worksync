package com.eclectics.worksync.projects.entity;
import jakarta.persistence.*;
import java.io.Serializable;
import java.util.*;
@Embeddable
public class ProjectPreferenceId implements Serializable {
 @Column(name="project_id",nullable=false) private UUID projectId;
 @Column(name="user_id",nullable=false) private UUID userId;
 protected ProjectPreferenceId() { }
 public ProjectPreferenceId(UUID projectId,UUID userId){this.projectId=projectId;this.userId=userId;}
 @Override public boolean equals(Object other){return other instanceof ProjectPreferenceId id && Objects.equals(projectId,id.projectId)&&Objects.equals(userId,id.userId);}
 @Override public int hashCode(){return Objects.hash(projectId,userId);}
}
