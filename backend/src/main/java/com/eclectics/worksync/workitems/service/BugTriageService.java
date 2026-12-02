package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.dto.AssignWorkItemRequest;
import com.eclectics.worksync.workitems.dto.BugResponse;
import com.eclectics.worksync.workitems.dto.TriageBugRequest;
import com.eclectics.worksync.workitems.entity.BugDetails;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemHistory;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.exception.InvalidAssigneeException;
import com.eclectics.worksync.workitems.exception.InvalidBugTransitionException;
import com.eclectics.worksync.workitems.exception.InvalidWorkItemRelationshipException;
import com.eclectics.worksync.workitems.exception.WorkItemNotFoundException;
import com.eclectics.worksync.workitems.repository.BugDetailsRepository;
import com.eclectics.worksync.workitems.repository.WorkItemHistoryRepository;
import com.eclectics.worksync.workitems.repository.WorkItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class BugTriageService {

    private final WorkItemRepository workItemRepository;
    private final BugDetailsRepository bugDetailsRepository;
    private final WorkItemHistoryRepository historyRepository;
    private final ProjectAccessService projectAccessService;

    public BugTriageService(
            WorkItemRepository workItemRepository,
            BugDetailsRepository bugDetailsRepository,
            WorkItemHistoryRepository historyRepository,
            ProjectAccessService projectAccessService) {
        this.workItemRepository = workItemRepository;
        this.bugDetailsRepository = bugDetailsRepository;
        this.historyRepository = historyRepository;
        this.projectAccessService = projectAccessService;
    }

    /**
     * Records a triage decision (ACCEPTED, INVALID, or DUPLICATE) for a REPORTED, TRIAGE, or REOPENED bug.
     */
    public BugResponse triageBug(
            UUID projectId,
            UUID bugId,
            UUID actorId,
            TriageBugRequest request) {

        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);
        projectAccessService.requireAction(projectId, actorId, ProjectAction.TRIAGE_BUG);

        WorkItem item = findBugInProject(projectId, bugId);
        BugDetails details = findBugDetails(bugId);

        WorkItemStatus currentStatus = item.getStatus();
        if (currentStatus != WorkItemStatus.REPORTED
                && currentStatus != WorkItemStatus.TRIAGE
                && currentStatus != WorkItemStatus.REOPENED) {
            throw new InvalidBugTransitionException(
                    "Bug cannot be triaged from status: " + currentStatus);
        }

        if (request.priority() != null) {
            item.updateDetails(null, null, request.priority());
        }

        String outcome = request.outcome().trim().toUpperCase();
        if ("ACCEPTED".equals(outcome)) {
            String reason = request.reason() != null ? request.reason().trim() : null;
            details.recordTriage("ACCEPTED", reason);
            if (currentStatus != WorkItemStatus.TRIAGE) {
                item.changeStatus(WorkItemStatus.TRIAGE);
            }
        } else {
            if (request.reason() == null || request.reason().isBlank()) {
                throw new IllegalArgumentException(
                        "A reason is required when marking a bug as " + outcome);
            }
            String triageReason = request.reason().trim();

            if ("DUPLICATE".equals(outcome)) {
                validateDuplicateReference(projectId, bugId, request.duplicateBugId());
                triageReason = triageReason + " (Duplicate of: " + request.duplicateBugId() + ")";
            }

            details.recordTriage(outcome, triageReason);
            if (currentStatus != WorkItemStatus.TRIAGE) {
                item.changeStatus(WorkItemStatus.TRIAGE);
            }
            item.changeStatus(WorkItemStatus.CLOSED);
        }

        WorkItem savedItem = workItemRepository.save(item);
        BugDetails savedDetails = bugDetailsRepository.save(details);
        historyRepository.save(new WorkItemHistory(
                UUID.randomUUID(),
                projectId,
                bugId,
                actorId,
                "BUG_TRIAGED",
                currentStatus.name(),
                savedItem.getStatus().name(),
                "Outcome: " + outcome + (savedDetails.getTriageReason() != null
                        ? " - " + savedDetails.getTriageReason() : "")
        ));
        return BugResponse.from(savedItem, savedDetails);
    }

    /**
     * Assigns or reassigns an eligible project member as the fixer for a triaged or reopened bug.
     */
    public BugResponse assignFixer(
            UUID projectId,
            UUID bugId,
            UUID actorId,
            AssignWorkItemRequest request) {

        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);
        projectAccessService.requireAction(projectId, actorId, ProjectAction.ASSIGN_WORK);
        projectAccessService.requireAssignableMember(projectId, request.assigneeId());

        WorkItem item = findBugInProject(projectId, bugId);
        BugDetails details = findBugDetails(bugId);

        WorkItemStatus currentStatus = item.getStatus();
        if (currentStatus != WorkItemStatus.TRIAGE
                && currentStatus != WorkItemStatus.ASSIGNED
                && currentStatus != WorkItemStatus.REOPENED) {
            throw new InvalidBugTransitionException(
                    "Cannot assign fixer when bug is in status: " + currentStatus);
        }

        if (details.getVerifierId() != null && details.getVerifierId().equals(request.assigneeId())) {
            throw new InvalidAssigneeException("The fixer cannot be the same user as the designated verifier");
        }

        UUID previousFixerId = details.getFixerId();
        details.assignFixer(request.assigneeId());
        item.assignTo(request.assigneeId());

        if (currentStatus == WorkItemStatus.TRIAGE || currentStatus == WorkItemStatus.REOPENED) {
            item.changeStatus(WorkItemStatus.ASSIGNED);
        }

        WorkItem savedItem = workItemRepository.save(item);
        BugDetails savedDetails = bugDetailsRepository.save(details);
        historyRepository.save(new WorkItemHistory(
                UUID.randomUUID(),
                projectId,
                bugId,
                actorId,
                "FIXER_ASSIGNED",
                previousFixerId != null ? previousFixerId.toString() : null,
                request.assigneeId().toString(),
                "Status: " + savedItem.getStatus().name()
        ));
        return BugResponse.from(savedItem, savedDetails);
    }

    private void validateDuplicateReference(UUID projectId, UUID bugId, UUID duplicateBugId) {
        if (duplicateBugId == null) {
            throw new IllegalArgumentException("duplicateBugId is required when outcome is DUPLICATE");
        }
        if (duplicateBugId.equals(bugId)) {
            throw new InvalidWorkItemRelationshipException("A bug cannot be marked as a duplicate of itself");
        }
        WorkItem duplicateTarget = workItemRepository.findByIdAndProjectId(duplicateBugId, projectId)
                .orElseThrow(() -> new WorkItemNotFoundException(
                        "Duplicate target bug not found in project: " + duplicateBugId));
        if (duplicateTarget.getType() != WorkItemType.BUG) {
            throw new InvalidWorkItemRelationshipException(
                    "Duplicate target must be a BUG: " + duplicateBugId);
        }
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
