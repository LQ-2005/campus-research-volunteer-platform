package org.yanyuan.volunteer.roster.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AccountAccess;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.application.dto.ApplicationResult;
import org.yanyuan.volunteer.application.mapper.ApplicationRepository;
import org.yanyuan.volunteer.application.mapper.IdempotencyRepository;
import org.yanyuan.volunteer.application.service.ScheduleConflictPolicy;
import org.yanyuan.volunteer.application.service.SeatAllocationService;
import org.yanyuan.volunteer.audit.mapper.DisclosureRepository;
import org.yanyuan.volunteer.audit.mapper.DisclosureRepository.Disclosed;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.audit.service.DisclosureService;
import org.yanyuan.volunteer.opportunity.service.OpportunityAccess;
import org.yanyuan.volunteer.roster.dto.ApplicationRosterItem;
import org.yanyuan.volunteer.roster.dto.PageOfRosterApplications;
import org.yanyuan.volunteer.roster.mapper.RosterRepository;

import static org.yanyuan.volunteer.application.dto.ApplicationResult.error;

@Service
public class RosterService {
    private static final Set<String> APPLICATION_STATUSES = Set.of(
            "PENDING", "CONFIRMED", "CANCELLED", "REJECTED", "EXPIRED", "COMPLETED", "ABSENT", "INVALIDATED");
    // 授权行 visible_phase='CONFIRMED'：确认及之后的阶段（完成、缺席）可见联系方式。
    private static final Set<String> CONTACT_VISIBLE_STATUSES = Set.of("CONFIRMED", "COMPLETED", "ABSENT");
    private final AuthService auth;
    private final AccountAccess accounts;
    private final OpportunityAccess activities;
    private final SeatAllocationService seats;
    private final ApplicationRepository applications;
    private final IdempotencyRepository requests;
    private final RosterRepository rosters;
    private final DisclosureRepository disclosures;
    private final DisclosureService snapshots;
    private final AuditService audit;
    private final Cache<UUID, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public RosterService(AuthService auth, AccountAccess accounts, OpportunityAccess activities,
                         SeatAllocationService seats, ApplicationRepository applications,
                         IdempotencyRepository requests, RosterRepository rosters,
                         DisclosureRepository disclosures, DisclosureService snapshots, AuditService audit) {
        this.auth = auth;
        this.accounts = accounts;
        this.activities = activities;
        this.seats = seats;
        this.applications = applications;
        this.requests = requests;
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

    // ADR-003：先锁活动，再锁参与者账号，最后锁报名行；确认的时段复核依赖账号锁串行化跨活动报名。
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ApplicationResult decide(String token, UUID applicationId, String decision, String reason, UUID key) {
        var user = auth.current(token);
        UUID actor = user.accountId();
        if (attempts.get(actor, k -> new AtomicInteger()).incrementAndGet() > 60) {
            return error(429, "TOO_MANY_ATTEMPTS", "审核请求过于频繁");
        }
        var located = applications.findTarget(applicationId);
        if (located.isEmpty()) return error(404, "RESOURCE_NOT_FOUND", "报名不存在");
        var activity = activities.lockSnapshot(located.get().opportunityId());
        if (activity.isEmpty()) return error(404, "RESOURCE_NOT_FOUND", "报名不存在");
        // 运营者身份没有决定权；只有本活动组织者能审核。
        var meta = rosters.findActivity(located.get().opportunityId()).orElseThrow();
        if (!actor.equals(meta.ownerId())) {
            throw new DecisionDeniedException(actor, activity.get().id(), applicationId);
        }
        accounts.lockParticipant(located.get().participantId());
        var current = applications.lockTarget(applicationId);
        if (current.isEmpty()) return error(404, "RESOURCE_NOT_FOUND", "报名不存在");

        var scope = new IdempotencyRepository.Key(actor, applicationId, key);
        var replay = requests.begin("LIST-02", scope, hash(decision, reason), 200, ApplicationRosterItem.class);
        if (replay.isPresent()) return replay.get();

        var result = decide(current.get(), meta, activity.get(), decision, reason, actor, key);
        requests.complete("LIST-02", scope, result);
        return result;
    }

    private ApplicationResult decide(ApplicationRepository.ApplicationTarget application,
                                     RosterRepository.Activity meta, OpportunityAccess.Snapshot activity,
                                     String decision, String reason, UUID actor, UUID key) {
        if (reason != null && reason.length() > 500) return invalidBody("reason");
        if (!"CONFIRM".equals(decision) && !"REJECT".equals(decision)) return invalidBody("decision");
        Instant now = activities.now();
        if (!"RECRUITING".equals(activity.status()) || activity.slots().isEmpty()
                || !activity.slots().getFirst().startAt().isAfter(now)) {
            return error(409, "STATE_CONFLICT", "活动已开始或不可审核");
        }
        if (!"PENDING".equals(application.status())) {
            return error(409, "STATE_CONFLICT", switch (application.status()) {
                case "CONFIRMED" -> "报名已确认";
                case "REJECTED" -> "报名已拒绝";
                default -> "当前报名状态不可审核";
            });
        }
        return "CONFIRM".equals(decision)
                ? confirm(application, meta, activity, actor, key, now)
                : reject(application, meta, activity, actor, key, now);
    }

    private ApplicationResult confirm(ApplicationRepository.ApplicationTarget application,
                                      RosterRepository.Activity meta, OpportunityAccess.Snapshot activity,
                                      UUID actor, UUID key, Instant now) {
        // 确认前复核参与者全部已确认时段；冲突时保留原预占，名额不变。
        var conflicts = ScheduleConflictPolicy.conflicts(activity.slots(),
                applications.confirmed(application.participantId(), activity.id()));
        if (!conflicts.isEmpty()) {
            return error(409, "SCHEDULE_CONFLICT", "参与者已确认活动时段冲突", null,
                    conflicts.stream().map(c -> Map.of("opportunityId", c.opportunityId().toString()))
                            .distinct().toList());
        }
        if (!applications.decide(application.id(), "CONFIRMED")) {
            return error(409, "STATE_CONFLICT", "当前报名状态不可审核");
        }
        audit.recordDecision(actor, activity.id(), application.id(), key, "CONFIRMED");
        return new ApplicationResult(200, item(application, meta, activity, "CONFIRMED", now));
    }

    private ApplicationResult reject(ApplicationRepository.ApplicationTarget application,
                                     RosterRepository.Activity meta, OpportunityAccess.Snapshot activity,
                                     UUID actor, UUID key, Instant now) {
        // 条件状态更新是释放守卫，拒绝与取消、超时共用，仅成功改变状态才释放一次预占。
        if (!applications.decide(application.id(), "REJECTED")) {
            return error(409, "STATE_CONFLICT", "当前报名状态不可审核");
        }
        // 活动仍可招募时登记唯一补位事件，供后续补位处理器按序处理。
        seats.release(activity.id(), application.id(), activity.open(now));
        audit.recordDecision(actor, activity.id(), application.id(), key, "REJECTED");
        return new ApplicationResult(200, item(application, meta, activity, "REJECTED", now));
    }

    private ApplicationRosterItem item(ApplicationRepository.ApplicationTarget application,
                                       RosterRepository.Activity meta, OpportunityAccess.Snapshot activity,
                                       String status, Instant now) {
        var view = resolve(List.of(application.id()), now);
        var start = activity.slots().stream().map(s -> s.startAt()).min(Instant::compareTo).orElse(null);
        var end = activity.slots().stream().map(s -> s.endAt()).max(Instant::compareTo).orElse(null);
        return new ApplicationRosterItem(application.id(), activity.id(), meta.title(), status,
                application.submittedAt(), start, end,
                view.contactOf(application.id(), status), view.expiredOf(application.id()));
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

    private String hash(String decision, String reason) {
        try {
            String normalized = (decision == null ? "" : decision) + "\n" + (reason == null ? "" : reason);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private ApplicationResult invalidBody(String field) {
        return error(422, "FIELD_INVALID", "请检查审核请求", field,
                List.of(Map.of("field", field, "message", "字段缺失或无效")));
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

    public static class DecisionDeniedException extends RuntimeException {
        private final UUID actor;
        private final UUID opportunity;
        private final UUID application;

        DecisionDeniedException(UUID actor, UUID opportunity, UUID application) {
            this.actor = actor;
            this.opportunity = opportunity;
            this.application = application;
        }

        public UUID actor() { return actor; }
        public UUID opportunity() { return opportunity; }
        public UUID application() { return application; }
    }

    public static class InvalidQueryException extends RuntimeException {
        private final String field;

        InvalidQueryException(String field) {
            this.field = field;
        }

        public String field() { return field; }
    }
}
