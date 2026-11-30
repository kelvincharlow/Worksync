package com.eclectics.worksync.projects.repository;
import org.springframework.data.jpa.repository.JpaRepository;
import com.eclectics.worksync.projects.entity.*;
public interface ProjectWorkspacePreferenceRepository extends JpaRepository<ProjectWorkspacePreference,ProjectPreferenceId> { }
