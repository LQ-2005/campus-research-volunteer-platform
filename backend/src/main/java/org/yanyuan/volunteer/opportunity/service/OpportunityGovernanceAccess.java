package org.yanyuan.volunteer.opportunity.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.opportunity.mapper.OpportunityRepository;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OpportunityGovernanceAccess {
    private final OpportunityRepository opportunities;

    public OpportunityGovernanceAccess(OpportunityRepository opportunities) {
        this.opportunities = opportunities;
    }

    public UUID lockOwner(UUID id) {
        return opportunities.lockOwner(id).orElseThrow(OpportunityQueryService.NotFoundException::new);
    }

    public void unpublish(UUID id) {
        if (!opportunities.unpublish(id)) throw new WithdrawalService.ConflictException();
    }
}
