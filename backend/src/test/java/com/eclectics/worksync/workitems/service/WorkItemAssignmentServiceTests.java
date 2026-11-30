package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.projects.exception.ProjectArchivedException;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.dto.AssignWorkItemRequest;
import com.eclectics.worksync.workitems.dto.WorkItemResponse;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.exception.InvalidAssigneeException;
import com.eclectics.worksync.workitems.exception.WorkItemNotFoundException;
import com.eclectics.worksync.workitems.repository.WorkItemRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkItemAssignmentServiceTests {

    @Mock
    private WorkItemRepository workItemRepository;

    @Mock
    private ProjectAccessService projectAccessService;

    @InjectMocks
    private WorkItemAssignmentService assignmentService;

    private final UUID projectId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private final UUID targetAssigneeId = UUID.randomUUID();
    private final UUID workItemId = UUID.randomUUID();

    @Test
    @DisplayName("Manager successfully assigns an active member to a task")
    void assignWorkItem_success() {
        WorkItem item = new WorkItem(
                workItemId, projectId, WorkItemType.TASK,
                "Implement login", "Details", WorkItemPriority.HIGH,
                actorId, null, null
        );

        when(workItemRepository.findByIdAndProjectId(workItemId, projectId))
                .thenReturn(Optional.of(item));
        when(workItemRepository.save(any(WorkItem.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AssignWorkItemRequest request = new AssignWorkItemRequest(targetAssigneeId);

        WorkItemResponse response = assignmentService.assignWorkItem(
                projectId, actorId, workItemId, request);

        assertThat(response.assigneeId()).isEqualTo(targetAssigneeId);

        // Verify security contract checks
        verify(projectAccessService).requireWritable(projectId);
        verify(projectAccessService).requireAction(
                projectId, actorId, ProjectAction.ASSIGN_WORK);
        verify(projectAccessService).requireAssignableMember(
                projectId, targetAssigneeId);
    }

    @Test
    @DisplayName("Throws ProjectArchivedException when project is archived")
    void assignWorkItem_archivedProject_fails() {
        doThrow(new ProjectArchivedException())
                .when(projectAccessService).requireWritable(projectId);

        AssignWorkItemRequest request = new AssignWorkItemRequest(targetAssigneeId);

        assertThatThrownBy(() -> assignmentService.assignWorkItem(
                projectId, actorId, workItemId, request))
                .isInstanceOf(ProjectArchivedException.class);
    }

    @Test
    @DisplayName("Throws ProjectAccessDeniedException when actor lacks ASSIGN_WORK action")
    void assignWorkItem_unauthorizedActor_fails() {
        doThrow(new ProjectAccessDeniedException())
                .when(projectAccessService).requireAction(
                        projectId, actorId, ProjectAction.ASSIGN_WORK);

        AssignWorkItemRequest request = new AssignWorkItemRequest(targetAssigneeId);

        assertThatThrownBy(() -> assignmentService.assignWorkItem(
                projectId, actorId, workItemId, request))
                .isInstanceOf(ProjectAccessDeniedException.class);
    }

    @Test
    @DisplayName("Throws InvalidAssigneeException when target is not an eligible project member")
    void assignWorkItem_ineligibleTarget_fails() {
        doThrow(new InvalidAssigneeException("Candidate is not an active member"))
                .when(projectAccessService).requireAssignableMember(
                        projectId, targetAssigneeId);

        AssignWorkItemRequest request = new AssignWorkItemRequest(targetAssigneeId);

        assertThatThrownBy(() -> assignmentService.assignWorkItem(
                projectId, actorId, workItemId, request))
                .isInstanceOf(InvalidAssigneeException.class)
                .hasMessageContaining("Candidate is not an active member");
    }

    @Test
    @DisplayName("Throws WorkItemNotFoundException when work item does not exist in project")
    void assignWorkItem_itemNotFound_fails() {
        when(workItemRepository.findByIdAndProjectId(workItemId, projectId))
                .thenReturn(Optional.empty());

        AssignWorkItemRequest request = new AssignWorkItemRequest(targetAssigneeId);

        assertThatThrownBy(() -> assignmentService.assignWorkItem(
                projectId, actorId, workItemId, request))
                .isInstanceOf(WorkItemNotFoundException.class);
    }
}