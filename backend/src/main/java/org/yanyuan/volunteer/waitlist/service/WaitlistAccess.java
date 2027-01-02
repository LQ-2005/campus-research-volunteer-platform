package org.yanyuan.volunteer.waitlist.service;

import java.util.Collection;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.waitlist.mapper.WaitlistRepository;

@Service
public class WaitlistAccess {
    private final WaitlistRepository records;

    public WaitlistAccess(WaitlistRepository records) {
        this.records = records;
    }

    public boolean isWaiting(UUID id, UUID actor) { return records.isWaiting(id, actor); }
    public boolean hasPriority(UUID id) { return records.hasPriority(id); }

    @Transactional(propagation = Propagation.MANDATORY)
    public Collection<UUID> invalidateForWithdrawal(UUID opportunityId) {
        return records.invalidateForWithdrawal(opportunityId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registerPromotion(UUID opportunityId, UUID applicationId) {
        records.registerPromotion(opportunityId, applicationId);
    }
}
