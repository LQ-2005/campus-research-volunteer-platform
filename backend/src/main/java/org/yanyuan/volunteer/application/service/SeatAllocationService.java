package org.yanyuan.volunteer.application.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.opportunity.service.CapacityAccess;
import org.yanyuan.volunteer.waitlist.service.WaitlistAccess;

@Service
public class SeatAllocationService {
    private final CapacityAccess capacity;
    private final WaitlistAccess waitlist;

    public SeatAllocationService(CapacityAccess capacity, WaitlistAccess waitlist) {
        this.capacity = capacity;
        this.waitlist = waitlist;
    }

    // 活动已加锁，普通报名不能占用待补位的名额。
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean reserve(UUID id, int count) {
        return !waitlist.hasPriority(id) && capacity.occupy(id, count);
    }

    // 旧状态条件更新成功后释放一次，并在仍可补位时登记唯一补位事件。
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(UUID id, UUID applicationId, boolean promotable) {
        if (!capacity.release(id, 1)) throw new IllegalStateException("名额释放失败");
        if (promotable) waitlist.registerPromotion(id, applicationId);
    }
}
