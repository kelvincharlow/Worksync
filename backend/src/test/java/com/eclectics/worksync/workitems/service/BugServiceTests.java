package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.projects.exception.ProjectArchivedException;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.dto.BugHistoryResponse;
import com.eclectics.worksync.workitems.dto.BugResponse;
import com.eclectics.worksync.workitems.dto.ReportBugRequest;
import com.eclectics.worksync.workitems.dto.SubmitBugFixRequest;
import com.eclectics.worksync.workitems.entity.BugDetails;
import com.eclectics.worksync.workitems.entity.BugSeverity;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemHistory;
import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.exception.InvalidBugTransitionException;
import com.eclectics.worksync.workitems.exception.WorkItemNotFoundException;
import com.eclectics.worksync.workitems.repository.BugDetailsRepository;
import com.eclectics.worksync.workitems.repository.WorkItemHistoryRepository;
import com.eclectics.worksync.workitems.repository.WorkItemRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BugServiceTests {

    @Mock private WorkItemRepository workItemRepository;
    @Mock private BugDetailsRepository bugDetailsRepository;
    @Mock private WorkItemHistoryRepository historyRepository;
    @Mock private ProjectAccessService projectAccessService;

    @InjectMocks
    private BugService bugService;

    private final UUID projectId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @Test
    void reportBug_createsReportedBugDetailsAndHistory() {
        ReportBugRequest request = new ReportBugRequest(
                "Login button unresponsive",
                "Auth UI",
                BugSeverity.HIGH,
                "1. Open /login 2. Click Sign in",
                "Submits login form",
                "Nothing happens",
                WorkItemPriority.HIGH,
                null
        );

        when(workItemRepository.save(any(WorkItem.class))).thenAnswer(i -> i.getArgument(0));
        when(bugDetailsRepository.save(any(BugDetails.class))).thenAnswer(i -> i.getArgument(0));

        BugResponse response = bugService.reportBug(projectId, actorId, request);

        assertThat(response.status()).isEqualTo(WorkItemStatus.REPORTED);
        assertThat(response.severity()).isEqualTo(BugSeverity.HIGH);
        assertThat(response.reporterId()).isEqualTo(actorId);
        verify(projectAccessService).requireWritable(projectId);
        verify(projectAccessService).requireAction(projectId, actorId, ProjectAction.REPORT_BUG);
        verify(historyRepository).save(any(WorkItemHistory.class));
    }

    @Test
    void reportBug_rejectsRelatedWorkItemFromAnotherProject() {
        UUID foreignItemId = UUID.randomUUID();
        ReportBugRequest request = new ReportBugRequest(
                "Broken link",
                "Projects",
                BugSeverity.MEDIUM,
                "Steps",
                "Expected",
                "Actual",
                WorkItemPriority.MEDIUM,
                foreignItemId
        );

        when(workItemRepository.existsByIdAndProjectId(foreignItemId, projectId)).thenReturn(false);

        assertThatThrownBy(() -> bugService.reportBug(projectId, actorId, request))
                .isInstanceOf(WorkItemNotFoundException.class);
        verify(workItemRepository, never()).save(any());
    }

    @Test
    void reportBug_rejectsArchivedProject() {
        doThrow(new ProjectArchivedException()).when(projectAccessService).requireWritable(projectId);

        ReportBugRequest request = new ReportBugRequest(
                "Bug", "Area", BugSeverity.LOW, "Steps", "Exp", "Act", null, null);

        assertThatThrownBy(() -> bugService.reportBug(projectId, actorId, request))
                .isInstanceOf(ProjectArchivedException.class);
    }

    @Test
    void getBugs_blocksViewerAndFiltersByStatus() {
        doThrow(new ProjectAccessDeniedException())
                .when(projectAccessService).requireAction(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK);

        assertThatThrownBy(() -> bugService.getBugs(projectId, actorId, null, PageRequest.of(0, 20)))
                .isInstanceOf(ProjectAccessDeniedException.class);
    }

    @Test
    void getBugs_rejectsNonBugStatusFilter() {
        assertThatThrownBy(() -> bugService.getBugs(projectId, actorId, WorkItemStatus.TODO, PageRequest.of(0, 20)))
                .isInstanceOf(InvalidBugTransitionException.class);
    }

    @Test
    void getBugs_returnsPagedBugs() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = new WorkItem(bugId, projectId, WorkItemType.BUG, "Bug", null, null, actorId, null, null);
        BugDetails details = new BugDetails(bugId, BugSeverity.LOW, "API", "Steps", "Exp", "Act");

        when(workItemRepository.findAllByProjectIdAndType(eq(projectId), eq(WorkItemType.BUG), any()))
                .thenReturn(new PageImpl<>(List.of(bug)));
        when(bugDetailsRepository.findAllById(List.of(bugId))).thenReturn(List.of(details));

        Page<BugResponse> result = bugService.getBugs(projectId, actorId, null, PageRequest.of(0, 20));
        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent().getFirst().affectedArea()).isEqualTo("API");
    }

    @Test
    void submitFix_allowsAssignedFixerAndTransitionsToReadyForVerification() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = new WorkItem(bugId, projectId, WorkItemType.BUG, "Bug", null, null, UUID.randomUUID(), actorId, null);
        bug.changeStatus(WorkItemStatus.TRIAGE);
        bug.changeStatus(WorkItemStatus.ASSIGNED);
        bug.changeStatus(WorkItemStatus.IN_PROGRESS);

        BugDetails details = new BugDetails(bugId, BugSeverity.HIGH, "Auth", "Steps", "Exp", "Act");
        details.assignFixer(actorId);

        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));
        when(workItemRepository.save(any(WorkItem.class))).thenAnswer(i -> i.getArgument(0));

        BugResponse response = bugService.submitFix(
                projectId, bugId, actorId, new SubmitBugFixRequest("Fixed null check", "PR-42"));

        assertThat(response.status()).isEqualTo(WorkItemStatus.READY_FOR_VERIFICATION);
        assertThat(response.description()).contains("Fixed null check");
        verify(historyRepository).save(any(WorkItemHistory.class));
    }

    @Test
    void submitFix_rejectsNonFixer() {
        UUID bugId = UUID.randomUUID();
        UUID actualFixerId = UUID.randomUUID();
        WorkItem bug = new WorkItem(bugId, projectId, WorkItemType.BUG, "Bug", null, null, UUID.randomUUID(), actualFixerId, null);
        bug.changeStatus(WorkItemStatus.TRIAGE);
        bug.changeStatus(WorkItemStatus.ASSIGNED);
        bug.changeStatus(WorkItemStatus.IN_PROGRESS);

        BugDetails details = new BugDetails(bugId, BugSeverity.HIGH, "Auth", "Steps", "Exp", "Act");
        details.assignFixer(actualFixerId);

        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));

        assertThatThrownBy(() -> bugService.submitFix(
                projectId, bugId, actorId, new SubmitBugFixRequest("Fix", null)))
                .isInstanceOf(ProjectAccessDeniedException.class);
    }

    @Test
    void getBugHistory_returnsChronologicalHistory() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = new WorkItem(bugId, projectId, WorkItemType.BUG, "Bug", null, null, actorId, null, null);
        WorkItemHistory entry = new WorkItemHistory(
                UUID.randomUUID(), projectId, bugId, actorId, "BUG_REPORTED", null, "REPORTED", "Details");

        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(historyRepository.findAllByProjectIdAndWorkItemIdOrderByCreatedAtAsc(projectId, bugId))
                .thenReturn(List.of(entry));

        List<BugHistoryResponse> history = bugService.getBugHistory(projectId, actorId, bugId);
        assertThat(history).hasSize(1);
        assertThat(history.getFirst().action()).isEqualTo("BUG_REPORTED");
    }
}
