package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.dto.BugHistoryResponse;
import com.eclectics.worksync.workitems.dto.BugResponse;
import com.eclectics.worksync.workitems.dto.ReportBugRequest;
import com.eclectics.worksync.workitems.dto.SubmitBugFixRequest;
import com.eclectics.worksync.workitems.entity.BugDetails;
import com.eclectics.worksync.workitems.entity.WorkItem;
import com.eclectics.worksync.workitems.entity.WorkItemHistory;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.exception.InvalidBugTransitionException;
import com.eclectics.worksync.workitems.exception.WorkItemNotFoundException;
import com.eclectics.worksync.workitems.repository.BugDetailsRepository;
import com.eclectics.worksync.workitems.repository.WorkItemHistoryRepository;
import com.eclectics.worksync.workitems.repository.WorkItemRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class BugService {

    private final WorkItemRepository workItemRepository;
    private final BugDetailsRepository bugDetailsRepository;
    private final WorkItemHistoryRepository historyRepository;
    private final ProjectAccessService projectAccessService;

    public BugService(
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
     * Reports a new BUG with initial REPORTED status and required reproduction evidence.
     */
    public BugResponse reportBug(UUID projectId, UUID actorId, ReportBugRequest request) {
        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);
        projectAccessService.requireAction(projectId, actorId, ProjectAction.REPORT_BUG);
        projectAccessService.lockForMutation(projectId,actorId,ProjectAction.REPORT_BUG,"BUG");

        if (request.relatedWorkItemId() != null
                && !workItemRepository.existsByIdAndProjectId(request.relatedWorkItemId(), projectId)) {
            throw new WorkItemNotFoundException(
                    "Related work item not found in project: " + request.relatedWorkItemId());
        }

        UUID bugId = UUID.randomUUID();
        WorkItem bug = new WorkItem(
                bugId,
                projectId,
                WorkItemType.BUG,
                request.title(),
                null,
                request.priority(),
                actorId,
                null,
                request.relatedWorkItemId()
        );
        WorkItem savedItem = workItemRepository.save(bug);

        BugDetails details = new BugDetails(
                bugId,
                request.severity(),
                request.affectedArea(),
                request.reproductionSteps(),
                request.expectedResult(),
                request.actualResult()
        );
        BugDetails savedDetails = bugDetailsRepository.save(details);

        historyRepository.save(new WorkItemHistory(
                UUID.randomUUID(),
                projectId,
                bugId,
                actorId,
                "BUG_REPORTED",
                null,
                WorkItemStatus.REPORTED.name(),
                "Severity: " + request.severity() + ", Area: " + request.affectedArea().trim()
        ));

        return BugResponse.from(savedItem, savedDetails);
    }

    /**
     * Retrieves a single bug in the project (blocked for VIEWER).
     */
    @Transactional(readOnly = true)
    public BugResponse getBug(UUID projectId, UUID actorId, UUID bugId) {
        projectAccessService.requireAction(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK);

        WorkItem item = findBugInProject(projectId, bugId);
        BugDetails details = bugDetailsRepository.findById(bugId).orElse(null);
        return BugResponse.from(item, details);
    }

    /**
     * Lists project bugs with optional bug status filtering (blocked for VIEWER).
     */
    @Transactional(readOnly = true)
    public Page<BugResponse> getBugs(
            UUID projectId,
            UUID actorId,
            WorkItemStatus status,
            Pageable pageable) {

        projectAccessService.requireAction(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK);

        Page<WorkItem> page;
        if (status != null) {
            if (!status.isValidFor(WorkItemType.BUG)) {
                throw new InvalidBugTransitionException("Status " + status + " is not valid for BUG");
            }
            page = workItemRepository.findAllByProjectIdAndStatusAndType(
                    projectId, status, WorkItemType.BUG, pageable);
        } else {
            page = workItemRepository.findAllByProjectIdAndType(
                    projectId, WorkItemType.BUG, pageable);
        }

        Map<UUID, BugDetails> detailsById = bugDetailsRepository
                .findAllById(page.getContent().stream().map(WorkItem::getId).toList())
                .stream()
                .collect(Collectors.toMap(BugDetails::getWorkItemId, Function.identity()));

        return page.map(item -> BugResponse.from(item, detailsById.get(item.getId())));
    }

    /**
     * Transitions an ASSIGNED bug to IN_PROGRESS when the assigned fixer starts work.
     */
    public BugResponse startBugWork(UUID projectId, UUID bugId, UUID actorId) {
        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);
        projectAccessService.requireAction(projectId, actorId, ProjectAction.UPDATE_ASSIGNED_WORK);

        WorkItem item = findBugInProject(projectId, bugId);
        BugDetails details = findBugDetails(bugId);

        if (details.getFixerId() == null || !details.getFixerId().equals(actorId)) {
            throw new ProjectAccessDeniedException();
        }
        if (item.getStatus() != WorkItemStatus.ASSIGNED) {
            throw new InvalidBugTransitionException(
                    "Bug must be ASSIGNED before starting work, current status: " + item.getStatus());
        }

        item.changeStatus(WorkItemStatus.IN_PROGRESS);
        WorkItem saved = workItemRepository.save(item);
        historyRepository.save(new WorkItemHistory(
                UUID.randomUUID(),
                projectId,
                bugId,
                actorId,
                "BUG_WORK_STARTED",
                WorkItemStatus.ASSIGNED.name(),
                WorkItemStatus.IN_PROGRESS.name(),
                null
        ));
        return BugResponse.from(saved, details);
    }

    /**
     * Submits a fix for an IN_PROGRESS bug, transitioning it to READY_FOR_VERIFICATION.
     */
    public BugResponse submitFix(
            UUID projectId,
            UUID bugId,
            UUID actorId,
            SubmitBugFixRequest request) {

        projectAccessService.lockForMutation(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK, null);
        projectAccessService.requireWritable(projectId);
        projectAccessService.requireAction(projectId, actorId, ProjectAction.UPDATE_ASSIGNED_WORK);

        WorkItem item = findBugInProject(projectId, bugId);
        BugDetails details = findBugDetails(bugId);

        if (details.getFixerId() == null || !details.getFixerId().equals(actorId)) {
            throw new ProjectAccessDeniedException();
        }
        if (item.getStatus() != WorkItemStatus.IN_PROGRESS) {
            throw new InvalidBugTransitionException(
                    "Bug must be IN_PROGRESS to submit a fix, current status: " + item.getStatus());
        }

        String fixNotes = request.reference() != null && !request.reference().isBlank()
                ? request.fixSummary().trim() + "\nReference: " + request.reference().trim()
                : request.fixSummary().trim();
        item.updateDetails(null, fixNotes, null);
        item.changeStatus(WorkItemStatus.READY_FOR_VERIFICATION);

        WorkItem saved = workItemRepository.save(item);
        historyRepository.save(new WorkItemHistory(
                UUID.randomUUID(),
                projectId,
                bugId,
                actorId,
                "FIX_SUBMITTED",
                WorkItemStatus.IN_PROGRESS.name(),
                WorkItemStatus.READY_FOR_VERIFICATION.name(),
                fixNotes
        ));
        return BugResponse.from(saved, details);
    }

    /**
     * Retrieves chronological lifecycle history for a bug (blocked for VIEWER).
     */
    @Transactional(readOnly = true)
    public List<BugHistoryResponse> getBugHistory(UUID projectId, UUID actorId, UUID bugId) {
        projectAccessService.requireAction(projectId, actorId, ProjectAction.VIEW_INTERNAL_WORK);
        findBugInProject(projectId, bugId);
        return historyRepository.findAllByProjectIdAndWorkItemIdOrderByCreatedAtAsc(projectId, bugId)
                .stream()
                .map(BugHistoryResponse::fromEntity)
                .toList();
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
