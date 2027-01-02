package org.yanyuan.volunteer.waitlist.service;

import static org.yanyuan.volunteer.application.dto.ApplicationResult.error;
import static org.yanyuan.volunteer.application.dto.ApplicationResult.invalid;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AccountAccess;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.application.dto.ApplicationCreateRequest;
import org.yanyuan.volunteer.application.dto.ApplicationResult;
import org.yanyuan.volunteer.application.mapper.ApplicationRepository;
import org.yanyuan.volunteer.application.mapper.IdempotencyRepository;
import org.yanyuan.volunteer.application.service.EligibilityPolicy;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.audit.service.DisclosureService;
import org.yanyuan.volunteer.opportunity.service.OpportunityAccess;
import org.yanyuan.volunteer.opportunity.service.OpportunityAccess.Snapshot;
import org.yanyuan.volunteer.waitlist.dto.PageOfWaitlist;
import org.yanyuan.volunteer.waitlist.dto.WaitlistJoinResponse;
import org.yanyuan.volunteer.waitlist.mapper.WaitlistRepository;

/**
 * WL-01 加入候补队列：名额已满才可入队，入队不占名额、不向组织者披露，
 * 仅保存本次模板版本下的快照与本人授权。补位时的复核与顺延由后续增量实现。
 */
@Service
public class WaitlistService {
    private final AuthService auth;
    private final AccountAccess accounts;
    private final OpportunityAccess activities;
    private final ApplicationRepository applications;
    private final WaitlistRepository entries;
    private final IdempotencyRepository requests;
    private final DisclosureService disclosures;
    private final AuditService audit;
    private final Cache<UUID, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public WaitlistService(AuthService auth, AccountAccess accounts, OpportunityAccess activities,
                           ApplicationRepository applications, WaitlistRepository entries,
                           IdempotencyRepository requests, DisclosureService disclosures, AuditService audit) {
        this.auth = auth;
        this.accounts = accounts;
        this.activities = activities;
        this.applications = applications;
        this.entries = entries;
        this.requests = requests;
        this.disclosures = disclosures;
        this.audit = audit;
    }

    private static boolean participant(AuthService.CurrentUser user) {
        return user.roles().contains("PARTICIPANT") && !user.roles().contains("ADMIN");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ApplicationResult join(String token, UUID id, ApplicationCreateRequest request, UUID key) {
        var user = auth.current(token);
        if (!participant(user)) return error(403, "FORBIDDEN", "仅参与者可加入候补");
        UUID actor = user.accountId();
        if (attempts.get(actor, k -> new AtomicInteger()).incrementAndGet() > 60) {
            return error(429, "TOO_MANY_ATTEMPTS", "候补请求过于频繁");
        }

        // ADR-003：先锁活动，再锁参与者账号行，之后才登记幂等键并做业务校验。
        var activity = activities.lockSnapshot(id);
        var applicant = accounts.lockApplicant(token, actor);
        if (!participant(applicant.user())) return error(403, "FORBIDDEN", "仅参与者可加入候补");
        var scope = new IdempotencyRepository.Key(actor, id, key);
        var replay = requests.begin("WL-01", scope, request.fingerprint(), 201, WaitlistJoinResponse.class);
        if (replay.isPresent()) return replay.get();

        var result = activity.isEmpty() ? error(404, "RESOURCE_NOT_FOUND", "活动不存在")
                : enqueue(applicant, activity.get(), request, key);
        requests.complete("WL-01", scope, result);
        return result;
    }

    private ApplicationResult enqueue(AccountAccess.Applicant applicant, Snapshot activity,
                                      ApplicationCreateRequest request, UUID key) {
        var user = applicant.user();
        UUID actor = user.accountId();
        UUID id = activity.id();
        if (!activity.open(activities.now())) return error(409, "STATE_CONFLICT", "活动已截止或已开始，无法加入候补");
        if (!user.profileCompleted()) return error(422, "PROFILE_INCOMPLETE", "请补全基础档案与可参与时段");
        if (request.templateVersion() == null || request.templateVersion() < 1) return invalid("templateVersion");
        if (request.templateVersion() != activity.version()) return error(409, "STATE_CONFLICT", "模板已变更，请刷新并重新确认");
        if (!Boolean.TRUE.equals(request.disclosureConsent())) return invalid("disclosureConsent");
        String field = disclosures.invalidField(request.contactSnapshot(), request.extraFields(), activity.rules());
        if (field != null) return invalid(field);
        if (!EligibilityPolicy.checkEligibility(applicant, activity.eligibility())) {
            return error(422, "ELIGIBILITY_FAILED", "档案与活动资格要求不符或无法核实");
        }
        if (applications.active(id, actor)) return error(409, "STATE_CONFLICT", "已有有效报名，不能加入候补");
        if (applications.invited(id, actor)) return error(409, "STATE_CONFLICT", "已有待处理邀请，不能加入候补");
        if (entries.isWaiting(id, actor)) return error(409, "DUPLICATE_APPLICATION", "已在候补队列中");
        if (activity.remaining() > 0) return error(409, "STATE_CONFLICT", "仍有名额，请直接报名");

        // 队列允许时段重叠，补位时重新核对；入队只写 WAITING 记录与候补侧临时授权，不占名额。
        UUID waitlistId = UUID.randomUUID();
        var joined = entries.join(waitlistId, id, actor);
        disclosures.grantWaitlist(waitlistId, activity.version(), activity.disclosure(), activity.rules(),
                request.contactSnapshot(), request.extraFields());
        audit.queued(actor, id, waitlistId, key);
        return new ApplicationResult(201, new WaitlistJoinResponse(waitlistId, id, entries.title(id),
                (int) joined.position(), "WAITING", joined.joinedAt(), null));
    }

    public static class ForbiddenException extends RuntimeException {}

    /** WL-02 主动退出：true 表示已退出；false 表示活动或候补记录不存在。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean leave(String token, UUID id) {
        var user = auth.current(token);
        if (!participant(user)) throw new ForbiddenException();
        UUID actor = user.accountId();

        // ADR-003：先锁活动，再锁参与者账号行，之后做条件状态更新。
        if (activities.lockSnapshot(id).isEmpty()) return false;
        accounts.lockParticipant(actor);
        var left = entries.leave(id, actor);
        if (left.isEmpty()) return false;
        audit.left(actor, id, left.get());
        return true;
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

    /** WL-03 本人候补分页列表：position 按有效队列实时计算，补位确认时限由服务端计算。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageOfWaitlist listMine(String token, int page, int size) {
        var user = auth.current(token);
        if (!participant(user)) throw new ForbiddenException();
        if (page < 1) throw new InvalidQueryException("page");
        if (size < 1 || size > 20) throw new InvalidQueryException("size");
        UUID actor = user.accountId();
        long total = entries.countMine(actor);
        long pages = Math.ceilDiv(total, size);
        long offset = (page - 1L) * size;
        if (offset >= total) return new PageOfWaitlist(List.of(), page, size, total, pages);
        var items = entries.findMine(actor, size, offset).stream()
                .map(row -> new WaitlistJoinResponse(row.id(), row.opportunityId(), row.title(),
                        (int) entries.positionOf(row.opportunityId(), row.ticket(), row.status()),
                        row.status(), row.joinedAt(), promotionDeadline(row)))
                .toList();
        return new PageOfWaitlist(items, page, size, total, pages);
    }

    // 审核补位进入待审时，补位确认时限取报名 deadline；其余状态不适用。
    private Instant promotionDeadline(WaitlistRepository.WaitlistRow row) {
        return "PROMOTED".equals(row.status()) && "PENDING".equals(row.applicationStatus()) ? row.deadline() : null;
    }
}
