package org.yanyuan.volunteer.application.service;

import java.util.Collection;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.application.mapper.RegistrationRepository;

@Service
public class RegistrationAccess {
    private final RegistrationRepository records;

    public RegistrationAccess(RegistrationRepository records) {
        this.records = records;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Collection<UUID> invalidateForWithdrawal(UUID opportunityId) {
        return records.invalidateForWithdrawal(opportunityId);
    }
}
