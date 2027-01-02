package org.yanyuan.volunteer.opportunity.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.opportunity.mapper.OpportunityRepository;

@Service
public class CapacityAccess {
    private final OpportunityRepository activities;

    public CapacityAccess(OpportunityRepository activities) {
        this.activities = activities;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean occupy(UUID id, int count) {
        if (count < 1) throw new IllegalArgumentException();
        return activities.occupy(id, count);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean release(UUID id, int count) {
        if (count < 1) throw new IllegalArgumentException();
        return activities.release(id, count);
    }
}
