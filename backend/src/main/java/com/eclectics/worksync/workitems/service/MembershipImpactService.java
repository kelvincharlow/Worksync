package com.eclectics.worksync.workitems.service;

import com.eclectics.worksync.workitems.repository.WorkItemRepository;
import java.sql.Connection;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Read-only M3 assessment inside a caller-owned writable READ_COMMITTED transaction.
 * Caller MUST hold Users lifecycle -> Project write -> affected membership locks until commit.
 * All assignment/lifecycle writers must enter the same ProjectAccessService lock boundary.
 * No work, history or assignment is changed; only unresolved operational references matter.
 */
@Service
public class MembershipImpactService {
    public record Eligibility(boolean internal,boolean tasks,boolean structures) { }
    private final WorkItemRepository items;
    public MembershipImpactService(WorkItemRepository items){this.items=items;}
    @Transactional(propagation=Propagation.MANDATORY,isolation=Isolation.READ_COMMITTED,readOnly=false)
    public boolean hasUnresolvedImpact(UUID project,UUID user,Eligibility next) {
        if(TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !Integer.valueOf(Connection.TRANSACTION_READ_COMMITTED).equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel()))
            throw new IllegalStateException("Membership impact requires the locked writable transaction");
        return items.countBlockingMembershipReferences(project,user,next.internal(),next.tasks(),next.structures())>0;
    }
}
