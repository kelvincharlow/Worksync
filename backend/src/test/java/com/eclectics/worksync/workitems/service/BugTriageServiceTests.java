package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.dto.AssignWorkItemRequest;
import com.eclectics.worksync.workitems.dto.BugResponse;
import com.eclectics.worksync.workitems.dto.TriageBugRequest;
import com.eclectics.worksync.workitems.entity.BugDetails;
import com.eclectics.worksync.workitems.entity.BugSeverity;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemHistory;
import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.exception.InvalidAssigneeException;
import com.eclectics.worksync.workitems.exception.InvalidBugTransitionException;
import com.eclectics.worksync.workitems.exception.InvalidWorkItemRelationshipException;
import com.eclectics.worksync.workitems.repository.BugDetailsRepository;
import com.eclectics.worksync.workitems.repository.WorkItemHistoryRepository;
import com.eclectics.worksync.workitems.repository.WorkItemRepository;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BugTriageServiceTests {

    @Mock private WorkItemRepository workItemRepository;
    @Mock private BugDetailsRepository bugDetailsRepository;
    @Mock private WorkItemHistoryRepository historyRepository;
    @Mock private ProjectAccessService projectAccessService;

    @InjectMocks
    private BugTriageService bugTriageService;

    private final UUID projectId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @Test
    void triageBug_acceptedMovesReportedToTriageAndUpdatesPriority() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = new WorkItem(bugId, projectId, WorkItemType.BUG, "Bug", null, WorkItemPriority.LOW, actorId, null, null);
        BugDetails details = new BugDetails(bugId, BugSeverity.HIGH, "UI", "Steps", "Exp", "Act");

        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));
        when(workItemRepository.save(any(WorkItem.class))).thenAnswer(i -> i.getArgument(0));
        when(bugDetailsRepository.save(any(BugDetails.class))).thenAnswer(i -> i.getArgument(0));

        BugResponse response = bugTriageService.triageBug(
                projectId, bugId, actorId,
                new TriageBugRequest("ACCEPTED", WorkItemPriority.URGENT, "Confirmed", null));

        assertThat(response.status()).isEqualTo(WorkItemStatus.TRIAGE);
        assertThat(response.priority()).isEqualTo(WorkItemPriority.URGENT);
        assertThat(response.triageOutcome()).isEqualTo("ACCEPTED");
        verify(projectAccessService).requireAction(projectId, actorId, ProjectAction.TRIAGE_BUG);
        verify(historyRepository).save(any(WorkItemHistory.class));
    }

    @Test
    void triageBug_invalidRequiresReasonAndClosesBug() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = new WorkItem(bugId, projectId, WorkItemType.BUG, "Bug", null, null, actorId, null, null);
        BugDetails details = new BugDetails(bugId, BugSeverity.LOW, "UI", "Steps", "Exp", "Act");

        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));

        assertThatThrownBy(() -> bugTriageService.triageBug(
                projectId, bugId, actorId,
                new TriageBugRequest("INVALID", null, "   ", null)))
                .isInstanceOf(IllegalArgumentException.class);

        when(workItemRepository.save(any(WorkItem.class))).thenAnswer(i -> i.getArgument(0));
        when(bugDetailsRepository.save(any(BugDetails.class))).thenAnswer(i -> i.getArgument(0));

        BugResponse closed = bugTriageService.triageBug(
                projectId, bugId, actorId,
                new TriageBugRequest("INVALID", null, "Works as designed", null));

        assertThat(closed.status()).isEqualTo(WorkItemStatus.CLOSED);
        assertThat(closed.triageOutcome()).isEqualTo("INVALID");
    }

    @Test
    void triageBug_duplicateRejectsSelfReference() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = new WorkItem(bugId, projectId, WorkItemType.BUG, "Bug", null, null, actorId, null, null);
        BugDetails details = new BugDetails(bugId, BugSeverity.LOW, "UI", "Steps", "Exp", "Act");

        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));

        assertThatThrownBy(() -> bugTriageService.triageBug(
                projectId, bugId, actorId,
                new TriageBugRequest("DUPLICATE", null, "Same issue", bugId)))
                .isInstanceOf(InvalidWorkItemRelationshipException.class);
    }

    @Test
    void assignFixer_transitionsTriageToAssignedAndRejectsSameAsVerifier() {
        UUID bugId = UUID.randomUUID();
        UUID verifierId = UUID.randomUUID();
        UUID fixerId = UUID.randomUUID();

        WorkItem bug = new WorkItem(bugId, projectId, WorkItemType.BUG, "Bug", null, null, actorId, null, null);
        bug.changeStatus(WorkItemStatus.TRIAGE);

        BugDetails details = new BugDetails(bugId, BugSeverity.MEDIUM, "API", "Steps", "Exp", "Act");
        details.designateVerifier(verifierId);

        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));

        assertThatThrownBy(() -> bugTriageService.assignFixer(
                projectId, bugId, actorId, new AssignWorkItemRequest(verifierId)))
                .isInstanceOf(InvalidAssigneeException.class);

        when(workItemRepository.save(any(WorkItem.class))).thenAnswer(i -> i.getArgument(0));
        when(bugDetailsRepository.save(any(BugDetails.class))).thenAnswer(i -> i.getArgument(0));

        BugResponse assigned = bugTriageService.assignFixer(
                projectId, bugId, actorId, new AssignWorkItemRequest(fixerId));

        assertThat(assigned.status()).isEqualTo(WorkItemStatus.ASSIGNED);
        assertThat(assigned.fixerId()).isEqualTo(fixerId);
        verify(projectAccessService).requireAssignableMember(projectId, fixerId);
        verify(historyRepository).save(any(WorkItemHistory.class));
    }

    @Test
    void assignFixer_rejectsReportedStatusBeforeTriage() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = new WorkItem(bugId, projectId, WorkItemType.BUG, "Bug", null, null, actorId, null, null);
        BugDetails details = new BugDetails(bugId, BugSeverity.MEDIUM, "API", "Steps", "Exp", "Act");

        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));

        assertThatThrownBy(() -> bugTriageService.assignFixer(
                projectId, bugId, actorId, new AssignWorkItemRequest(UUID.randomUUID())))
                .isInstanceOf(InvalidBugTransitionException.class);
    }
}
