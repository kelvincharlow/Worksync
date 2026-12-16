package com.eclectics.worksync.projects.repository;
import com.eclectics.worksync.projects.entity.ProjectMember;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ProjectMemberRepository extends JpaRepository<ProjectMember, UUID> {
    org.springframework.data.domain.Page<ProjectMember> findByProjectId(UUID projectId, org.springframework.data.domain.Pageable page);
    Optional<ProjectMember> findByProjectIdAndUserId(UUID projectId, UUID userId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select m from ProjectMember m where m.projectId=:projectId and m.userId in :ids order by m.userId")
    java.util.List<ProjectMember> lockParticipants(@org.springframework.data.repository.query.Param("projectId") UUID projectId,
            @org.springframework.data.repository.query.Param("ids") java.util.Collection<UUID> ids);
    @org.springframework.data.jpa.repository.Query("""
        select new com.eclectics.worksync.projects.dto.ProjectMemberAccess(p.id,m.userId,m.role,m.responsibility,
            case when p.ownerUserId=:actor then true else false end,p.status)
        from Project p join ProjectMember m on m.projectId=p.id where p.id=:project and m.userId=:actor
        """)
    Optional<com.eclectics.worksync.projects.dto.ProjectMemberAccess> findCurrentAccess(
            @org.springframework.data.repository.query.Param("project") UUID project,
            @org.springframework.data.repository.query.Param("actor") UUID actor);
    @org.springframework.data.jpa.repository.Query("""
        select new com.eclectics.worksync.projects.dto.ProjectMemberAccess(p.id,m.userId,m.role,m.responsibility,
            case when p.ownerUserId=m.userId then true else false end,p.status)
        from Project p join ProjectMember m on m.projectId=p.id where p.id=:project
        """)
    java.util.List<com.eclectics.worksync.projects.dto.ProjectMemberAccess> findAllCurrentAccess(
        @org.springframework.data.repository.query.Param("project") UUID project);
}
