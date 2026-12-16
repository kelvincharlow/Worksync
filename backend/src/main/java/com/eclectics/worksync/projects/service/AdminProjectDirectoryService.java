package com.eclectics.worksync.projects.service;

import com.eclectics.worksync.projects.dto.*;
import com.eclectics.worksync.projects.entity.ProjectStatus;
import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.projects.repository.ProjectRepository;
import com.eclectics.worksync.users.entity.*;
import com.eclectics.worksync.users.exception.UserNotFoundException;
import com.eclectics.worksync.users.service.*;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true)
public class AdminProjectDirectoryService {
    private final ProjectRepository projects;
    private final UserService users;
    private final UserDirectoryService directory;
    public AdminProjectDirectoryService(ProjectRepository projects,UserService users,UserDirectoryService directory) {
        this.projects=projects;this.users=users;this.directory=directory;
    }
    public AdminProjectPageResponse list(UUID actor,ProjectStatus status,int page,int size) {
        // Recheck the current database account, not the token's role or organization grants.
        try {
            var account=users.getUserById(actor);
            if(account.role()!=SystemRole.ADMIN||account.status()!=AccountStatus.ACTIVE)throw new ProjectAccessDeniedException();
        } catch(UserNotFoundException missing) {throw new ProjectAccessDeniedException();}
        if(page<0||size<1||size>100||(long)page*size>Integer.MAX_VALUE)throw new IllegalArgumentException("Invalid pagination");
        var result=projects.findAdministrativeDirectory(status,PageRequest.of(page,size,Sort.by(Sort.Direction.DESC,"createdAt","id")));
        var ownerIds=result.getContent().stream().map(AdminProjectRow::ownerUserId).filter(Objects::nonNull).distinct().toList();
        var owners=directory.findSelections(ownerIds);
        var content=result.getContent().stream().map(p->new AdminProjectResponse(p.id(),p.name(),p.status(),
            p.ownerUserId()==null?null:owners.containsKey(p.ownerUserId())?owners.get(p.ownerUserId()).displayName():"Unavailable",
            p.createdAt(),p.membershipCount())).toList();
        return new AdminProjectPageResponse(content,page,size,result.getTotalElements());
    }
}
