package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.projects.entity.ProjectAction;
import com.eclectics.worksync.projects.service.ProjectAccessService;
import com.eclectics.worksync.workitems.entity.*;
import com.eclectics.worksync.workitems.dto.*;
import com.eclectics.worksync.workitems.repository.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;

/** Database-filtered current-user selectors. Never a substitute for record mutation checks. */
@Service @Transactional(readOnly=true)
public class PersonalWorkQueueService {
 private final WorkItemRepository items; private final BugDetailsRepository bugs; private final ProjectAccessService access;
 public PersonalWorkQueueService(WorkItemRepository items,BugDetailsRepository bugs,ProjectAccessService access){this.items=items;this.bugs=bugs;this.access=access;}
 private Pageable bounded(Pageable p){
  if(p.isUnpaged()||p.getPageSize()<1||p.getPageSize()>100||p.getOffset()>Integer.MAX_VALUE)throw new IllegalArgumentException("Invalid page");
  for(var o:p.getSort())if(!Set.of("createdAt","updatedAt","title","priority","status","id").contains(o.getProperty()))throw new IllegalArgumentException("Invalid sort");
  return PageRequest.of(p.getPageNumber(),p.getPageSize(),p.getSort().and(Sort.by("id")));
 }
 private Specification<WorkItem> filter(UUID project,UUID actor,WorkItemStatus status,WorkItemType type,
     boolean mine,boolean unassigned,boolean reported,boolean verifying,boolean triage){
  if((mine?1:0)+(unassigned?1:0)+(reported?1:0)+(verifying?1:0)>1)throw new IllegalArgumentException("Conflicting queue selectors");
  return (root,q,cb)->{
   var predicates=new ArrayList<jakarta.persistence.criteria.Predicate>();
   predicates.add(cb.equal(root.get("projectId"),project));
   if(type!=null)predicates.add(cb.equal(root.get("type"),type));
   if(status!=null)predicates.add(cb.equal(root.get("status"),status));
   if(mine&&type==WorkItemType.BUG){var sub=q.subquery(UUID.class);var b=sub.from(BugDetails.class);
    sub.select(b.get("workItemId")).where(cb.equal(b.get("fixerId"),actor));predicates.add(root.get("id").in(sub));
    if(status==null)predicates.add(cb.notEqual(root.get("status"),WorkItemStatus.CLOSED));
   }else if(mine)predicates.add(cb.equal(root.get("assigneeId"),actor));
   if(unassigned)predicates.add(cb.isNull(root.get("assigneeId")));
   if(reported)predicates.add(cb.equal(root.get("creatorId"),actor));
   if(verifying){var sub=q.subquery(UUID.class);var b=sub.from(BugDetails.class);
    sub.select(b.get("workItemId")).where(cb.equal(b.get("verifierId"),actor));
    predicates.add(root.get("id").in(sub));predicates.add(cb.equal(root.get("status"),WorkItemStatus.READY_FOR_VERIFICATION));}
   if(triage)predicates.add(root.get("status").in(WorkItemStatus.REPORTED,WorkItemStatus.TRIAGE,WorkItemStatus.REOPENED));
   return cb.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
  };
 }
 /** Keep the original Java/API behavior unless the caller explicitly requests main work. */
 public WorkItemPageResponse work(UUID project,UUID actor,WorkItemStatus status,WorkItemType type,boolean mine,boolean unassigned,Pageable page){
  return work(project,actor,status,type,mine,unassigned,true,page);
 }
 private Specification<WorkItem> mainWork(){
  return (root,q,cb)->{
   var parents=q.subquery(UUID.class);var parent=parents.from(WorkItem.class);
   parents.select(parent.get("id")).where(cb.equal(parent.get("projectId"),root.get("projectId")),
       cb.equal(parent.get("type"),WorkItemType.TASK),cb.equal(parent.get("id"),root.get("parentId")));
   return cb.not(cb.and(cb.equal(root.get("type"),WorkItemType.TASK),cb.exists(parents)));
  };
 }
 public WorkItemPageResponse work(UUID project,UUID actor,WorkItemStatus status,WorkItemType type,boolean mine,boolean unassigned,boolean includeSubtasks,Pageable page){
  access.requireAction(project,actor,ProjectAction.VIEW_INTERNAL_WORK);
  Specification<WorkItem> spec=filter(project,actor,status,type,mine,unassigned,false,false,false);
  if(!includeSubtasks)spec=spec.and(mainWork());
  if(type==null&&(mine||unassigned))spec=spec.and((root,q,cb)->cb.notEqual(root.get("type"),WorkItemType.BUG));
  return WorkItemPageResponse.fromPage(items.findAll(spec,bounded(page)).map(WorkItemResponse::fromEntity));
 }
 public Page<BugResponse> bugs(UUID project,UUID actor,WorkItemStatus status,boolean mine,boolean reported,boolean verifying,boolean triage,Pageable page){
  access.requireAction(project,actor,ProjectAction.VIEW_INTERNAL_WORK);
  if(status!=null&&!status.isValidFor(WorkItemType.BUG))throw new IllegalArgumentException("Invalid bug status");
  var found=items.findAll(filter(project,actor,status,WorkItemType.BUG,mine,false,reported,verifying,triage),bounded(page));
  var details=new HashMap<UUID,BugDetails>();bugs.findAllById(found.map(WorkItem::getId).getContent()).forEach(b->details.put(b.getWorkItemId(),b));
  return found.map(i->BugResponse.from(i,details.get(i.getId())));
 }
 public record Summary(long assignedWork,long inProgressWork,long bugsToFix,long fixesToVerify,long bugsReported,long triageBugs,long unassignedWork){}
 public Summary summary(UUID project,UUID actor){
  access.requireAction(project,actor,ProjectAction.VIEW_INTERNAL_WORK);
  Specification<WorkItem> nonBug=((Specification<WorkItem>)(root,q,cb)->cb.notEqual(root.get("type"),WorkItemType.BUG)).and(mainWork());
  return new Summary(items.count(filter(project,actor,null,null,true,false,false,false,false).and(nonBug)),
   items.count(filter(project,actor,WorkItemStatus.IN_PROGRESS,null,true,false,false,false,false).and(nonBug)),
   items.count(filter(project,actor,null,WorkItemType.BUG,true,false,false,false,false)),
   items.count(filter(project,actor,null,WorkItemType.BUG,false,false,false,true,false)),
   items.count(filter(project,actor,null,WorkItemType.BUG,false,false,true,false,false)),
   items.count(filter(project,actor,null,WorkItemType.BUG,false,false,false,false,true)),
   items.count(filter(project,actor,null,null,false,true,false,false,false).and(nonBug)));
 }
}
