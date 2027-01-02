package org.yanyuan.volunteer.roster.service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.audit.mapper.DisclosureRepository;
import org.yanyuan.volunteer.audit.mapper.DisclosureRepository.Disclosed;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.audit.service.DisclosureService;
import org.yanyuan.volunteer.roster.dto.ApplicationRosterItem;
import org.yanyuan.volunteer.roster.dto.PageOfRosterApplications;
import org.yanyuan.volunteer.roster.mapper.RosterRepository;

@Service
public class RosterService {
    private static final Set<String> APPLICATION_STATUSES = Set.of(
            "PENDING", "CONFIRMED", "CANCELLED", "REJECTED", "EXPIRED", "COMPLETED", "ABSENT", "INVALIDATED");
    // 授权行 visible_phase='CONFIRMED'：确认及之后的阶段（完成、缺席）可见联系方式。
    private static final Set<String> CONTACT_VISIBLE_STATUSES = Set.of("CONFIRMED", "COMPLETED", "ABSENT");
    private final AuthService auth;
    private final RosterRepository rosters;
    private final DisclosureRepository disclosures;
    private final DisclosureService snapshots;
    private final AuditService audit;

    public RosterService(AuthService auth, RosterRepository rosters, DisclosureRepository disclosures,
                         DisclosureService snapshots, AuditService audit) {
        this.auth = auth;
        this.rosters = rosters;
        this.disclosures = disclosures;
        this.snapshots = snapshots;
        this.audit = audit;
    }

    // 计数、名单与联系方式读取共享事务快照；运营者查看的留痕审计需要可写事务，同一事务提交。
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public PageOfRosterApplications list(String token, UUID opportunityId, String status, int page, int size) {
        var user = auth.current(token);
        if (page < 1) throw new InvalidQueryException("page");
        if (size < 1 || size > 20) throw new InvalidQueryException("size");
        if (status != null && !APPLICATION_STATUSES.contains(status)) throw new InvalidQueryException("status");
        var activity = rosters.findActivity(opportunityId);
        if (activity.isEmpty()) throw new NotFoundException();
        boolean operator = user.roles().contains("ADMIN");
        boolean organizer = user.accountId().equals(activity.get().ownerId());
        if (!organizer && !operator) throw new DeniedException(user.accountId(), opportunityId);

        long total = rosters.count(opportunityId, status);
        long pages = Math.ceilDiv(total, size);
        long offset = (page - 1L) * size;
        List<ApplicationRosterItem> items = List.of();
        if (offset < total) {
            Instant now = rosters.currentTime();
            items = rosters.findPage(opportunityId, status, size, offset, ids -> resolve(ids, now));
        }
        // 运营者查看名单必须留痕；本活动组织者的常规查看不写审计。
        if (operator) audit.recordRosterViewed(user.accountId(), opportunityId);
        return new PageOfRosterApplications(items, page, size, total, pages);
    }

    private RosterRepository.ContactResolver.ContactView resolve(List<UUID> applications, Instant now) {
        Map<UUID, Map<String, String>> visible = new HashMap<>();
        Map<UUID, Boolean> expired = new HashMap<>();
        for (Disclosed field : disclosures.load(applications)) {
            boolean expiredAccess = field.revokedAt() != null || !field.retainUntil().isAfter(now);
            expired.merge(field.applicationId(), expiredAccess, Boolean::logicalOr);
            visible.computeIfAbsent(field.applicationId(), id -> new HashMap<>());
            if (expiredAccess) continue;
            String value = field.encrypted() != null
                    ? snapshots.decrypt(field.applicationId(), field.fieldCode(), field.encrypted())
                    : field.plaintext();
            if (value != null) visible.get(field.applicationId()).put(field.fieldCode(), value);
        }
        return new RosterRepository.ContactResolver.ContactView() {
            @Override
            public Map<String, String> contactOf(UUID application, String status) {
                // 未到可见阶段（如待审核）或保留期已过时，即使授权存在也不披露。
                if (!CONTACT_VISIBLE_STATUSES.contains(status) || expired.getOrDefault(application, false)) {
                    return null;
                }
                var contact = visible.get(application);
                return contact == null || contact.isEmpty() ? null : contact;
            }

            @Override
            public boolean expiredOf(UUID application) {
                return expired.getOrDefault(application, false);
            }
        };
    }

    public static class NotFoundException extends RuntimeException {}

    public static class DeniedException extends RuntimeException {
        private final UUID actor;
        private final UUID opportunity;

        DeniedException(UUID actor, UUID opportunity) {
            this.actor = actor;
            this.opportunity = opportunity;
        }

        public UUID actor() { return actor; }
        public UUID opportunity() { return opportunity; }
    }

    public static class InvalidQueryException extends RuntimeException {
        private final String field;

        InvalidQueryException(String field) {
            this.field = field;
        }

        public String field() { return field; }
    }
}
