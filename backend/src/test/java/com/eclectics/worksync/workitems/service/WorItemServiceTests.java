package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.dto.ProjectMemberAccess;
import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.entity.ProjectResponsibility;
import com.eclectics.worksync.projects.entity.ProjectRole;
import com.eclectics.worksync.projects.entity.ProjectStatus;
import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.dto.CreateWorkItemRequest;
import com.eclectics.worksync.workitems.dto.UpdateWorkItemRequest;
import com.eclectics.worksync.workitems.dto.WorkItemPageResponse;
import com.eclectics.worksync.workitems.dto.WorkItemResponse;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.exception.InvalidAssigneeException;
import com.eclectics.worksync.workitems.exception.WorkItemNotFoundException;
import com.eclectics.worksync.workitems.repository.WorkItemRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkItemServiceTests {

    @Mock
    private WorkItemRepository workItemRepository;

    @Mock
    private WorkItemRelationshipService relationshipService;

    @Mock
    private ProjectAccessService projectAccessService;

    @Mock
    private EntityManager entityManager;

    @InjectMocks
    private WorkItemServiceImpl workItemService;

    private final UUID projectId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @BeforeEach
    void injectEntityManager() {
        ReflectionTestUtils.setField(workItemService, "entityManager", entityManager);
    }

    @Test
    @DisplayName("Manager creates a story successfully with security and action checks")
    void createWorkItem_managerStory_success() {
        CreateWorkItemRequest request = new CreateWorkItemRequest(
                WorkItemType.STORY, "User Dashboard",
                "Display cards", WorkItemPriority.HIGH,
                null, null, null
        );

        when(projectAccessService.getMemberAccess(projectId, actorId))
                .thenReturn(new ProjectMemberAccess(
                        projectId, actorId, ProjectRole.MANAGER, 
                        null, false, ProjectStatus.ACTIVE));
        when(workItemRepository.save(any(WorkItem.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        WorkItemResponse response = workItemService.createWorkItem(
                projectId, actorId, request);

        assertThat(response.id()).isNotNull();
        assertThat(response.title()).isEqualTo("User Dashboard");
        assertThat(response.type()).isEqualTo(WorkItemType.STORY);

        verify(projectAccessService).requireWritable(projectId);
        verify(projectAccessService).requireAction(
                projectId, actorId, ProjectAction.CREATE_STORY);
    }

    @Test
    @DisplayName("Developer cannot create an official task")
    void createWorkItem_developerTaskCreation_denied() {
        CreateWorkItemRequest request = new CreateWorkItemRequest(
                WorkItemType.TASK, "Fix bug in auth",
                "Details", WorkItemPriority.MEDIUM,
                null, null, null
        );

        when(projectAccessService.getMemberAccess(projectId, actorId))
                .thenReturn(new ProjectMemberAccess(
                        projectId, actorId, ProjectRole.MEMBER, 
                        ProjectResponsibility.DEVELOPER, false, ProjectStatus.ACTIVE));
        assertThatThrownBy(() -> workItemService.createWorkItem(projectId, actorId, request))
                .isInstanceOf(ProjectAccessDeniedException.class);
        verify(workItemRepository, never()).save(any(WorkItem.class));
    }

    @Test
    @DisplayName("Developer cannot create a task for another participant")
    void createWorkItem_developerAssigningToOther_throwsException() {
        UUID otherUserId = UUID.randomUUID();
        CreateWorkItemRequest request = new CreateWorkItemRequest(
                WorkItemType.TASK, "Develop API", null, null,
                otherUserId, null, null
        );

        when(projectAccessService.getMemberAccess(projectId, actorId))
                .thenReturn(new ProjectMemberAccess(
                        projectId, actorId, ProjectRole.MEMBER, 
                        ProjectResponsibility.DEVELOPER, false, ProjectStatus.ACTIVE));

        assertThatThrownBy(() -> workItemService.createWorkItem(
                projectId, actorId, request))
                .isInstanceOf(ProjectAccessDeniedException.class);
    }

    @Test
    @DisplayName("Developer attempting to create an Epic throws ProjectAccessDeniedException")
    void createWorkItem_developerCreatingEpic_throwsException() {
        CreateWorkItemRequest request = new CreateWorkItemRequest(
                WorkItemType.EPIC, "Q1 Roadmap", null, null,
                null, null, null
        );

        when(projectAccessService.getMemberAccess(projectId, actorId))
                .thenReturn(new ProjectMemberAccess(
                        projectId, actorId, ProjectRole.MEMBER, 
                        ProjectResponsibility.DEVELOPER, false, ProjectStatus.ACTIVE));

        assertThatThrownBy(() -> workItemService.createWorkItem(
                projectId, actorId, request))
                .isInstanceOf(ProjectAccessDeniedException.class);
    }

    @Test
    @DisplayName("Retrieves an existing work item by ID and verifies VIEW_INTERNAL_WORK")
    void getWorkItem_success() {
        UUID workItemId = UUID.randomUUID();
        WorkItem item = new WorkItem(
                workItemId, projectId, WorkItemType.TASK,
                "Existing Task", "Desc", WorkItemPriority.LOW,
                actorId, null, null
        );

        when(workItemRepository.findByIdAndProjectId(workItemId, projectId))
                .thenReturn(Optional.of(item));

        // 3 arguments (projectId, actorId, workItemId)
        WorkItemResponse response = workItemService.getWorkItem(
                projectId, actorId, workItemId);

        assertThat(response.id()).isEqualTo(workItemId);
        assertThat(response.title()).isEqualTo("Existing Task");
        verify(projectAccessService).requireAction(
                projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK);
    }

    @Test
    @DisplayName("Throws WorkItemNotFoundException when retrieving non-existent item")
    void getWorkItem_notFound_throwsException() {
        UUID nonExistentId = UUID.randomUUID();
        when(workItemRepository.findByIdAndProjectId(nonExistentId, projectId))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> workItemService.getWorkItem(
                projectId, actorId, nonExistentId))
                .isInstanceOf(WorkItemNotFoundException.class);
    }

    @Test
    @DisplayName("Returns paginated work items and verifies VIEW_INTERNAL_WORK")
    void getWorkItems_returnsPaginatedResponse() {
        WorkItem item = new WorkItem(
                UUID.randomUUID(), projectId, WorkItemType.TASK,
                "Task 1", null, null, actorId, null, null
        );
        Pageable pageable = PageRequest.of(0, 20);

        when(workItemRepository.findAllByProjectId(projectId, pageable))
                .thenReturn(new PageImpl<>(List.of(item), pageable, 1));

        WorkItemPageResponse response = workItemService.getWorkItems(
                projectId, actorId, null, null, pageable);

        assertThat(response.content()).hasSize(1);
        assertThat(response.totalElements()).isEqualTo(1);
        verify(projectAccessService).requireAction(
                projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK);
    }

    @Test
    @DisplayName("Updates permitted fields, checks developer ownership, and verifies project is writable")
    void updateWorkItem_success() {
        UUID workItemId = UUID.randomUUID();
        WorkItem item = new WorkItem(
                workItemId, projectId, WorkItemType.TASK,
                "Old Title", "Old Desc", WorkItemPriority.LOW,
                actorId, actorId, null
        );

        when(projectAccessService.getMemberAccess(projectId, actorId))
                .thenReturn(new ProjectMemberAccess(
                        projectId, actorId, ProjectRole.MEMBER, 
                        ProjectResponsibility.DEVELOPER, false, ProjectStatus.ACTIVE));
        when(workItemRepository.findByIdAndProjectId(workItemId, projectId))
                .thenReturn(Optional.of(item));
        when(workItemRepository.save(any(WorkItem.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UpdateWorkItemRequest updateRequest = new UpdateWorkItemRequest(
                "New Title", "New Desc",
                WorkItemStatus.IN_PROGRESS,
                WorkItemPriority.URGENT,
                null
        );

        WorkItemResponse response = workItemService.updateWorkItem(
                projectId, workItemId, actorId, updateRequest);

        assertThat(response.title()).isEqualTo("New Title");
        assertThat(response.status()).isEqualTo(WorkItemStatus.IN_PROGRESS);
        verify(projectAccessService).requireWritable(projectId);
        verify(projectAccessService).requireAction(
                projectId, actorId, ProjectAction.UPDATE_ASSIGNED_WORK);
    }
}