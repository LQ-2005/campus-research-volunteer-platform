package org.yanyuan.volunteer.application.service;

import static org.yanyuan.volunteer.application.dto.ApplicationResult.error;
import static org.yanyuan.volunteer.application.dto.ApplicationResult.invalid;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AccountAccess;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.application.dto.ApplicationCancelResponse;
import org.yanyuan.volunteer.application.dto.ApplicationCreateRequest;
import org.yanyuan.volunteer.application.dto.ApplicationResult;
import org.yanyuan.volunteer.application.dto.ApplicationResult.ApplicationCreateResponse;
import org.yanyuan.volunteer.application.dto.PageOfApplications;
import org.yanyuan.volunteer.application.mapper.ApplicationRepository;
import org.yanyuan.volunteer.application.mapper.IdempotencyRepository;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.audit.service.DisclosureService;
import org.yanyuan.volunteer.notification.service.ApplicationNotificationService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest.Schedule;
import org.yanyuan.volunteer.opportunity.service.OpportunityAccess;
import org.yanyuan.volunteer.opportunity.service.OpportunityAccess.Snapshot;
import org.yanyuan.volunteer.waitlist.service.WaitlistAccess;

@Service
public class ApplicationService {
    private static final Set<String> APPLICATION_STATUSES = Set.of(
            "PENDING", "CONFIRMED", "CANCELLED", "REJECTED", "EXPIRED", "COMPLETED", "ABSENT", "INVALIDATED");
    // 取消请求没有请求体，同一幂等键只对应一种请求摘要。
    private static final String NO_BODY_HASH =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    private final AuthService auth;
    private final AccountAccess accounts;
    private final OpportunityAccess activities;
    private final SeatAllocationService seats;
    private final ApplicationRepository applications;
    private final WaitlistAccess waitlist;
    private final IdempotencyRepository requests;
    private final DisclosureService disclosures;
    private final AuditService audit;
    private final ApplicationNotificationService notifications;
    private final Duration reviewWindow;
    private final Cache<UUID, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public ApplicationService(AuthService auth, AccountAccess accounts, OpportunityAccess activities,
                              SeatAllocationService seats, ApplicationRepository applications, WaitlistAccess waitlist,
                              IdempotencyRepository requests,
                              DisclosureService disclosures, AuditService audit, ApplicationNotificationService notifications,
                              @Value("${app.application.review-window}") Duration reviewWindow) {
        this.auth = auth;
        this.accounts = accounts;
        this.activities = activities;
        this.seats = seats;
        this.applications = applications;
        this.waitlist = waitlist;
        this.requests = requests;
        this.disclosures = disclosures;
        this.audit = audit;
        this.notifications = notifications;
        this.reviewWindow = reviewWindow;
    }

    private static boolean participant(AuthService.CurrentUser user) {
        return user.roles().contains("PARTICIPANT") && !user.roles().contains("ADMIN");
    }

    // 计数与分页共享只读快照，避免并发状态变更时总数和当前页不一致。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageOfApplications listMine(String token, String status, int page, int size) {
        var user = auth.current(token);
        if (!participant(user)) throw new ForbiddenException();
        if (page < 1) throw new InvalidQueryException("page");
        if (size < 1 || size > 20) throw new InvalidQueryException("size");
        if (status != null && !APPLICATION_STATUSES.contains(status)) throw new InvalidQueryException("status");
        UUID actor = user.accountId();
        long total = applications.countMine(actor, status);
        long pages = Math.ceilDiv(total, size);
        long offset = (page - 1L) * size;
        if (offset >= total) return new PageOfApplications(List.of(), page, size, total, pages);
        return new PageOfApplications(applications.findMine(actor, status, size, offset), page, size, total, pages);
    }

    // 仅用于详情页入口提示，实际提交时必须在锁内重新判断。
    public boolean canApply(AuthService.CurrentUser user, UUID id, String eligibility, List<Schedule> slots) {
        UUID actor = user.accountId();
        return participant(user) && user.profileCompleted()
                && EligibilityPolicy.checkEligibility(accounts.applicant(user), eligibility)
                && !applications.active(id, actor) && !applications.invited(id, actor)
                && !waitlist.isWaiting(id, actor) && !waitlist.hasPriority(id)
                && ScheduleConflictPolicy.conflicts(slots, applications.confirmed(actor, id)).isEmpty();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ApplicationResult submit(String token, UUID id, ApplicationCreateRequest request, UUID key) {
        var user = auth.current(token);
        if (!participant(user)) return error(403, "FORBIDDEN", "仅参与者可报名");
        UUID actor = user.accountId();
        if (attempts.get(actor, k -> new AtomicInteger()).incrementAndGet() > 60) {
            return error(429, "TOO_MANY_ATTEMPTS", "报名请求过于频繁");
        }

        // ADR-003：先锁活动，再锁账号，之后才读取已确认时段，跨活动报名也必须串行复核。
        var activity = activities.lockSnapshot(id);
        var applicant = accounts.lockApplicant(token, actor);
        if (!participant(applicant.user())) return error(403, "FORBIDDEN", "仅参与者可报名");
        var scope = new IdempotencyRepository.Key(actor, id, key);
        var replay = requests.begin("APP-01", scope, request.fingerprint(), 201, ApplicationCreateResponse.class);
        if (replay.isPresent()) return replay.get();

        var result = activity.isEmpty() ? error(404, "RESOURCE_NOT_FOUND", "活动不存在")
                : register(applicant, activity.get(), request, key);
        requests.complete("APP-01", scope, result);
        return result;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ApplicationResult cancel(String token, UUID applicationId, UUID key) {
        var user = auth.current(token);
        if (!participant(user)) return error(403, "FORBIDDEN", "仅参与者可取消报名");
        UUID actor = user.accountId();
        if (attempts.get(actor, k -> new AtomicInteger()).incrementAndGet() > 60) {
            return error(429, "TOO_MANY_ATTEMPTS", "取消请求过于频繁");
        }

        // ADR-003：先锁活动，再锁账号，最后锁报名行；拿锁后复核归属与状态。
        var located = applications.findTarget(applicationId);
        if (located.isEmpty()) return error(404, "RESOURCE_NOT_FOUND", "报名不存在");
        var activity = activities.lockSnapshot(located.get().opportunityId());
        if (activity.isEmpty()) return error(404, "RESOURCE_NOT_FOUND", "报名不存在");
        var applicant = accounts.lockApplicant(token, actor);
        if (!participant(applicant.user())) return error(403, "FORBIDDEN", "仅参与者可取消报名");
        var current = applications.lockTarget(applicationId);
        if (current.isEmpty()) return error(404, "RESOURCE_NOT_FOUND", "报名不存在");
        if (!actor.equals(current.get().participantId())) {
            throw new CancelDeniedException(actor, current.get().opportunityId(), applicationId);
        }
        var scope = new IdempotencyRepository.Key(actor, applicationId, key);
        var replay = requests.begin("APP-04", scope, NO_BODY_HASH, 200, ApplicationCancelResponse.class);
        if (replay.isPresent()) return replay.get();

        var result = cancel(current.get(), activity.get(), actor, key);
        requests.complete("APP-04", scope, result);
        return result;
    }

    private ApplicationResult cancel(ApplicationRepository.ApplicationTarget application, Snapshot activity,
                                     UUID actor, UUID key) {
        String status = application.status();
        if (!"PENDING".equals(status) && !"CONFIRMED".equals(status)) {
            return error(409, "STATE_CONFLICT", switch (status) {
                case "CANCELLED" -> "报名已取消";
                case "INVALIDATED" -> "该记录不可取消";
                default -> "当前报名状态不可取消";
            });
        }
        Instant now = activities.now();
        if (!"RECRUITING".equals(activity.status()) || activity.slots().isEmpty()
                || !activity.slots().getFirst().startAt().isAfter(now)) {
            return error(409, "STATE_CONFLICT", "活动已开始或不可取消，请联系组织者");
        }
        // 条件更新充当取消、拒绝与超时共用的释放守卫，仅成功改变状态时才释放一次名额。
        if (!applications.cancel(application.id(), actor)) return error(409, "STATE_CONFLICT", "当前报名状态不可取消");
        // 活动仍可招募时才登记补位事件；异步补位结果未确定，响应省略 promotedWaitlistEntry。
        seats.release(activity.id(), application.id(), activity.open(now));
        audit.cancelled(actor, activity.id(), application.id(), key);
        return new ApplicationResult(200, new ApplicationCancelResponse(
                application.id(), "CANCELLED", activity.remaining() + 1, null));
    }

    private ApplicationResult register(AccountAccess.Applicant applicant, Snapshot activity,
                                       ApplicationCreateRequest request, UUID key) {
        var user = applicant.user();
        UUID actor = user.accountId();
        UUID id = activity.id();
        if (!activity.open(activities.now())) return error(409, "STATE_CONFLICT", "活动当前不可报名");
        if (!user.profileCompleted()) return error(422, "PROFILE_INCOMPLETE", "请补全基础档案与可参与时段");
        if (request.templateVersion() == null || request.templateVersion() < 1) return invalid("templateVersion");
        if (request.templateVersion() != activity.version()) return error(409, "STATE_CONFLICT", "模板已变更，请刷新并重新确认");
        if (!Boolean.TRUE.equals(request.disclosureConsent())) return invalid("disclosureConsent");
        String field = disclosures.invalidField(request.contactSnapshot(), request.extraFields(), activity.rules());
        if (field != null) return invalid(field);
        if (!EligibilityPolicy.checkEligibility(applicant, activity.eligibility())) {
            return error(422, "ELIGIBILITY_FAILED", "档案与活动资格要求不符或无法核实");
        }
        if (applications.active(id, actor)) return error(409, "DUPLICATE_APPLICATION", "已有有效报名");
        if (applications.invited(id, actor) || waitlist.isWaiting(id, actor)) {
            return error(409, "STATE_CONFLICT", "已有待处理邀请或候补记录");
        }
        var conflicts = ScheduleConflictPolicy.conflicts(activity.slots(), applications.confirmed(actor, id));
        if (!conflicts.isEmpty()) return error(409, "SCHEDULE_CONFLICT", "与已确认活动时段冲突", null, conflicts);
        if (!seats.reserve(id, 1)) {
            if (!activity.open(activities.now())) return error(409, "STATE_CONFLICT", "活动当前不可报名");
            return error(409, "SEAT_FULL", "名额已满，可加入候补", null, List.of(Map.of("waitlistAvailable", true)));
        }

        UUID application = UUID.randomUUID();
        boolean direct = "DIRECT".equals(activity.mode());
        String status = direct ? "CONFIRMED" : "PENDING";
        Instant start = activity.slots().getFirst().startAt();
        Instant limit = activities.now().plus(reviewWindow);
        Instant deadline = direct ? null : (limit.isBefore(start) ? limit : start);
        applications.insert(application, id, actor, status, activity.version(), deadline);
        Instant end = activity.slots().stream().map(s -> s.endAt()).max(Instant::compareTo).orElseThrow();
        disclosures.grant(application, activity.version(), end, activity.disclosure(), activity.rules(),
                request.contactSnapshot(), request.extraFields());
        audit.submitted(actor, id, application, key, status);
        if (direct) notifications.confirmed(actor, application, user.emailVerified() && user.mailNotificationEnabled());
        return new ApplicationResult(201, new ApplicationCreateResponse(application, status, activity.remaining() - 1, false));
    }

    public static class ForbiddenException extends RuntimeException {}

    public static class CancelDeniedException extends RuntimeException {
        private final UUID actor;
        private final UUID opportunity;
        private final UUID application;

        CancelDeniedException(UUID actor, UUID opportunity, UUID application) {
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

        public String field() {
            return field;
        }
    }
}
