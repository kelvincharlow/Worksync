package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.dto.ProjectMemberAccess;
import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.entity.ProjectResponsibility;
import com.eclectics.worksync.projects.entity.ProjectRole;
import com.eclectics.worksync.projects.entity.ProjectStatus;
import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.dto.AssignBugVerifierRequest;
import com.eclectics.worksync.workitems.dto.BugResponse;
import com.eclectics.worksync.workitems.dto.VerifyBugRequest;
import com.eclectics.worksync.workitems.entity.BugDetails;
import com.eclectics.worksync.workitems.entity.BugSeverity;
import com.eclectics.worksync.workitems.entity.BugVerification;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemHistory;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.exception.InvalidBugTransitionException;
import com.eclectics.worksync.workitems.exception.InvalidBugVerifierException;
import com.eclectics.worksync.workitems.repository.BugDetailsRepository;
import com.eclectics.worksync.workitems.repository.BugVerificationRepository;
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
class BugVerificationServiceTests {

    @Mock private WorkItemRepository workItemRepository;
    @Mock private BugDetailsRepository bugDetailsRepository;
    @Mock private BugVerificationRepository bugVerificationRepository;
    @Mock private WorkItemHistoryRepository historyRepository;
    @Mock private ProjectAccessService projectAccessService;

    @InjectMocks
    private BugVerificationService bugVerificationService;

    private final UUID projectId = UUID.randomUUID();
    private final UUID leadId = UUID.randomUUID();
    private final UUID managerId = UUID.randomUUID();
    private final UUID fixerId = UUID.randomUUID();
    private final UUID qaId = UUID.randomUUID();
    private final UUID devId = UUID.randomUUID();

    @Test
    void designateVerifier_techLeadCannotDesignateNonQaFallback() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = readyBug(bugId);
        BugDetails details = new BugDetails(bugId, BugSeverity.HIGH, "API", "Steps", "Exp", "Act");
        details.assignFixer(fixerId);

        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));
        when(projectAccessService.getMemberAccess(projectId, leadId)).thenReturn(
                new ProjectMemberAccess(projectId, leadId, ProjectRole.MEMBER, ProjectResponsibility.TECHNICAL_LEAD, false, ProjectStatus.ACTIVE));
        when(projectAccessService.getMemberAccess(projectId, devId)).thenReturn(
                new ProjectMemberAccess(projectId, devId, ProjectRole.MEMBER, ProjectResponsibility.DEVELOPER, false, ProjectStatus.ACTIVE));

        assertThatThrownBy(() -> bugVerificationService.designateVerifier(
                projectId, bugId, leadId, new AssignBugVerifierRequest(devId)))
                .isInstanceOf(ProjectAccessDeniedException.class);
    }

    @Test
    void designateVerifier_managerCanDesignateNonQaFallback() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = readyBug(bugId);
        BugDetails details = new BugDetails(bugId, BugSeverity.HIGH, "API", "Steps", "Exp", "Act");
        details.assignFixer(fixerId);

        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));
        when(projectAccessService.getMemberAccess(projectId, managerId)).thenReturn(
                new ProjectMemberAccess(projectId, managerId, ProjectRole.MANAGER, null, true, ProjectStatus.ACTIVE));
        when(projectAccessService.getMemberAccess(projectId, devId)).thenReturn(
                new ProjectMemberAccess(projectId, devId, ProjectRole.MEMBER, ProjectResponsibility.DEVELOPER, false, ProjectStatus.ACTIVE));
        when(bugDetailsRepository.save(any(BugDetails.class))).thenAnswer(i -> i.getArgument(0));

        BugResponse response = bugVerificationService.designateVerifier(
                projectId, bugId, managerId, new AssignBugVerifierRequest(devId));

        assertThat(response.verifierId()).isEqualTo(devId);
        verify(projectAccessService).requireAction(projectId, managerId, ProjectAction.DESIGNATE_BUG_VERIFIER);
        verify(historyRepository).save(any(WorkItemHistory.class));
    }

    @Test
    void designateVerifier_rejectsFixerAsVerifier() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = readyBug(bugId);
        BugDetails details = new BugDetails(bugId, BugSeverity.HIGH, "API", "Steps", "Exp", "Act");
        details.assignFixer(fixerId);

        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));

        assertThatThrownBy(() -> bugVerificationService.designateVerifier(
                projectId, bugId, managerId, new AssignBugVerifierRequest(fixerId)))
                .isInstanceOf(InvalidBugVerifierException.class);
    }

    @Test
    void verifyBug_passClosesBugAndRecordsVerification() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = readyBug(bugId);
        BugDetails details = new BugDetails(bugId, BugSeverity.HIGH, "API", "Steps", "Exp", "Act");
        details.assignFixer(fixerId);
        details.designateVerifier(qaId);

        when(projectAccessService.getMemberAccess(projectId, qaId)).thenReturn(
                new ProjectMemberAccess(projectId, qaId, ProjectRole.MEMBER, ProjectResponsibility.QA_TESTER, false, ProjectStatus.ACTIVE));
        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));
        when(workItemRepository.save(any(WorkItem.class))).thenAnswer(i -> i.getArgument(0));

        BugResponse response = bugVerificationService.verifyBug(
                projectId, bugId, qaId, new VerifyBugRequest("PASS", "Verified in staging"));

        assertThat(response.status()).isEqualTo(WorkItemStatus.CLOSED);
        verify(bugVerificationRepository).save(any(BugVerification.class));
        verify(historyRepository).save(any(WorkItemHistory.class));
    }

    @Test
    void verifyBug_failReopensBug() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = readyBug(bugId);
        BugDetails details = new BugDetails(bugId, BugSeverity.HIGH, "API", "Steps", "Exp", "Act");
        details.assignFixer(fixerId);
        details.designateVerifier(qaId);

        when(projectAccessService.getMemberAccess(projectId, qaId)).thenReturn(
                new ProjectMemberAccess(projectId, qaId, ProjectRole.MEMBER, ProjectResponsibility.QA_TESTER, false, ProjectStatus.ACTIVE));
        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));
        when(workItemRepository.save(any(WorkItem.class))).thenAnswer(i -> i.getArgument(0));

        BugResponse response = bugVerificationService.verifyBug(
                projectId, bugId, qaId, new VerifyBugRequest("FAIL", "Still crashes on Safari"));

        assertThat(response.status()).isEqualTo(WorkItemStatus.REOPENED);
        verify(bugVerificationRepository).save(any(BugVerification.class));
    }

    @Test
    void verifyBug_rejectsUndesignatedVerifierOrWrongStatus() {
        UUID bugId = UUID.randomUUID();
        WorkItem bug = readyBug(bugId);
        BugDetails details = new BugDetails(bugId, BugSeverity.HIGH, "API", "Steps", "Exp", "Act");
        details.assignFixer(fixerId);
        details.designateVerifier(qaId);

        when(projectAccessService.getMemberAccess(projectId, devId)).thenReturn(
                new ProjectMemberAccess(projectId, devId, ProjectRole.MEMBER, ProjectResponsibility.DEVELOPER, false, ProjectStatus.ACTIVE));
        when(workItemRepository.findByIdAndProjectId(bugId, projectId)).thenReturn(Optional.of(bug));
        when(bugDetailsRepository.findById(bugId)).thenReturn(Optional.of(details));

        assertThatThrownBy(() -> bugVerificationService.verifyBug(
                projectId, bugId, devId, new VerifyBugRequest("PASS", null)))
                .isInstanceOf(InvalidBugVerifierException.class);

        bug.changeStatus(WorkItemStatus.CLOSED);
        when(projectAccessService.getMemberAccess(projectId, qaId)).thenReturn(
                new ProjectMemberAccess(projectId, qaId, ProjectRole.MEMBER, ProjectResponsibility.QA_TESTER, false, ProjectStatus.ACTIVE));

        assertThatThrownBy(() -> bugVerificationService.verifyBug(
                projectId, bugId, qaId, new VerifyBugRequest("PASS", null)))
                .isInstanceOf(InvalidBugTransitionException.class);
    }

    private WorkItem readyBug(UUID bugId) {
        WorkItem bug = new WorkItem(bugId, projectId, WorkItemType.BUG, "Bug", null, null, leadId, fixerId, null);
        bug.changeStatus(WorkItemStatus.TRIAGE);
        bug.changeStatus(WorkItemStatus.ASSIGNED);
        bug.changeStatus(WorkItemStatus.IN_PROGRESS);
        bug.changeStatus(WorkItemStatus.READY_FOR_VERIFICATION);
        return bug;
    }
}
