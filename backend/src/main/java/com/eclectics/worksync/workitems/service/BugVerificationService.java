package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.dto.ProjectMemberAccess;
import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.entity.ProjectResponsibility;
import com.eclectics.worksync.projects.entity.ProjectRole;
import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.dto.AssignBugVerifierRequest;
import com.eclectics.worksync.workitems.dto.BugResponse;
import com.eclectics.worksync.workitems.dto.VerifyBugRequest;
import com.eclectics.worksync.workitems.entity.BugDetails;
import com.eclectics.worksync.workitems.entity.BugVerification;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemHistory;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.exception.InvalidBugTransitionException;
import com.eclectics.worksync.workitems.exception.InvalidBugVerifierException;
import com.eclectics.worksync.workitems.exception.WorkItemNotFoundException;
import com.eclectics.worksync.workitems.repository.BugDetailsRepository;
import com.eclectics.worksync.workitems.repository.BugVerificationRepository;
import com.eclectics.worksync.workitems.repository.WorkItemHistoryRepository;
import com.eclectics.worksync.workitems.repository.WorkItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class BugVerificationService {

    private final WorkItemRepository workItemRepository;
    private final BugDetailsRepository bugDetailsRepository;
    private final BugVerificationRepository bugVerificationRepository;
    private final WorkItemHistoryRepository historyRepository;
    private final ProjectAccessService projectAccessService;

    public BugVerificationService(
            WorkItemRepository workItemRepository,
            BugDetailsRepository bugDetailsRepository,
            BugVerificationRepository bugVerificationRepository,
            WorkItemHistoryRepository historyRepository,
            ProjectAccessService projectAccessService) {
        this.workItemRepository = workItemRepository;
        this.bugDetailsRepository = bugDetailsRepository;
        this.bugVerificationRepository = bugVerificationRepository;
        this.historyRepository = historyRepository;
        this.projectAccessService = projectAccessService;
    }

    /**
     * Designates an independent eligible verifier for a specific bug.
     * Technical Leads may designate QA Testers; Managers may designate any eligible non-fixer fallback.
     */
    public BugResponse designateVerifier(
            UUID projectId,
            UUID bugId,
            UUID actorId,
            AssignBugVerifierRequest request) {

        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);
        projectAccessService.requireAction(projectId, actorId, ProjectAction.DESIGNATE_BUG_VERIFIER);

        WorkItem item = findBugInProject(projectId, bugId);
        BugDetails details = findBugDetails(bugId);

        if (item.getStatus() == WorkItemStatus.CLOSED) {
            throw new InvalidBugTransitionException("Cannot designate a verifier on a CLOSED bug");
        }

        if (details.getFixerId() != null && details.getFixerId().equals(request.verifierId())) {
            throw new InvalidBugVerifierException("The verifier cannot be the same user as the fixer");
        }

        projectAccessService.requireEligibleVerifier(projectId, details.getFixerId(), request.verifierId());

        ProjectMemberAccess actorAccess = projectAccessService.getMemberAccess(projectId, actorId);
        ProjectMemberAccess candidateAccess = projectAccessService.getMemberAccess(projectId, request.verifierId());

        if (actorAccess.role() != ProjectRole.MANAGER
                && candidateAccess.responsibility() != ProjectResponsibility.QA_TESTER) {
            throw new ProjectAccessDeniedException();
        }

        UUID previousVerifierId = details.getVerifierId();
        details.designateVerifier(request.verifierId());
        BugDetails savedDetails = bugDetailsRepository.save(details);
        historyRepository.save(new WorkItemHistory(
                UUID.randomUUID(),
                projectId,
                bugId,
                actorId,
                "VERIFIER_DESIGNATED",
                previousVerifierId != null ? previousVerifierId.toString() : null,
                request.verifierId().toString(),
                null
        ));
        return BugResponse.from(item, savedDetails);
    }

    /**
     * Records a PASS or FAIL verification attempt by the designated verifier.
     * PASS transitions the bug to CLOSED; FAIL transitions the bug to REOPENED.
     */
    public BugResponse verifyBug(
            UUID projectId,
            UUID bugId,
            UUID actorId,
            VerifyBugRequest request) {

        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);

        ProjectMemberAccess actorAccess = projectAccessService.getMemberAccess(projectId, actorId);
        projectAccessService.requireAction(projectId, actorId, ProjectAction.VERIFY_DESIGNATED_BUG);
        if (actorAccess.role() == ProjectRole.VIEWER) {
            throw new ProjectAccessDeniedException();
        }

        WorkItem item = findBugInProject(projectId, bugId);
        BugDetails details = findBugDetails(bugId);

        if (item.getStatus() != WorkItemStatus.READY_FOR_VERIFICATION) {
            throw new InvalidBugTransitionException(
                    "Bug must be READY_FOR_VERIFICATION to verify, current status: " + item.getStatus());
        }

        if (details.getVerifierId() == null || !details.getVerifierId().equals(actorId)) {
            throw new InvalidBugVerifierException(
                    "Only the designated verifier may verify this bug");
        }

        if (details.getFixerId() != null && details.getFixerId().equals(actorId)) {
            throw new InvalidBugVerifierException(
                    "The fixer cannot verify their own bug fix");
        }

        String normalizedResult = request.result().trim().toUpperCase();
        String notes = request.notes() != null ? request.notes().trim() : null;

        BugVerification verification = new BugVerification(
                UUID.randomUUID(),
                bugId,
                actorId,
                normalizedResult,
                notes
        );
        bugVerificationRepository.save(verification);

        if ("PASS".equals(normalizedResult)) {
            item.changeStatus(WorkItemStatus.CLOSED);
        } else {
            item.changeStatus(WorkItemStatus.REOPENED);
        }

        WorkItem savedItem = workItemRepository.save(item);
        historyRepository.save(new WorkItemHistory(
                UUID.randomUUID(),
                projectId,
                bugId,
                actorId,
                "BUG_VERIFIED",
                WorkItemStatus.READY_FOR_VERIFICATION.name(),
                savedItem.getStatus().name(),
                "Result: " + normalizedResult + (notes != null ? " - " + notes : "")
        ));
        return BugResponse.from(savedItem, details);
    }

    /**
     * Lists verification attempts for a bug (blocked for VIEWER).
     */
    @Transactional(readOnly = true)
    public List<BugVerification> getVerificationAttempts(UUID projectId, UUID actorId, UUID bugId) {
        projectAccessService.requireAction(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK);
        findBugInProject(projectId, bugId);
        return bugVerificationRepository.findAllByBugIdOrderByVerifiedAtDesc(bugId);
    }

    private WorkItem findBugInProject(UUID projectId, UUID bugId) {
        WorkItem item = workItemRepository.findByIdAndProjectId(bugId, projectId)
                .orElseThrow(() -> new WorkItemNotFoundException(bugId));
        if (item.getType() != WorkItemType.BUG) {
            throw new WorkItemNotFoundException("Work item is not a bug: " + bugId);
        }
        return item;
    }

    private BugDetails findBugDetails(UUID bugId) {
        return bugDetailsRepository.findById(bugId)
                .orElseThrow(() -> new WorkItemNotFoundException("Bug details not found: " + bugId));
    }
}
