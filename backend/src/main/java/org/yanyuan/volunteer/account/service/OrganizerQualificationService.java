package org.yanyuan.volunteer.account.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.dto.OrganizerApplication;
import org.yanyuan.volunteer.account.dto.OrganizerApplicationCreateRequest;
import org.yanyuan.volunteer.account.dto.PageOfOrganizerApplications;
import org.yanyuan.volunteer.account.mapper.AccountRepository;
import org.yanyuan.volunteer.account.mapper.OrganizerRequestRepository;

@Service
public class OrganizerQualificationService implements QualificationAccess {
    private final AuthService auth;
    private final OrganizerRequestRepository requests;
    private final AccountRepository accounts;
    private final ReviewConclusions conclusions;
    private final Cache<UUID, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public OrganizerQualificationService(AuthService auth, OrganizerRequestRepository requests,
                                         AccountRepository accounts, ReviewConclusions conclusions) {
        this.auth = auth;
        this.requests = requests;
        this.accounts = accounts;
        this.conclusions = conclusions;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID lockApplicant(UUID operator, UUID requestId) {
        UUID applicant = requests.applicant(requestId).orElseThrow(ApplicationNotFoundException::new);
        accounts.lockAccounts(operator, applicant);
        return applicant;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public OrganizerApplication applyDecision(UUID requestId, UUID applicant, boolean approve) {
        var result = requests.decide(requestId, applicant, approve)
                .orElseThrow(() -> new StateConflictException("申请已处理或归属已变更"));
        if (approve) {
            var account = accounts.findCurrentAccount(applicant).orElseThrow(ApplicationNotFoundException::new);
            if (!"ACTIVE".equals(account.accountStatus()) || !account.roles().contains("PARTICIPANT")
                    || account.roles().contains("ADMIN")) {
                throw new StateConflictException("申请人当前不具备授予资格的条件");
            }
            accounts.grantOrganizer(applicant);
        }
        return result;
    }

    @Override
    public PageOfOrganizerApplications listApplications(String status, int page, int size) {
        long total = requests.count(status);
        long offset = (page - 1L) * size;
        var items = requests.findPage(status, size, offset);
        return new PageOfOrganizerApplications(conclusions.attach(items), page, size, total, Math.ceilDiv(total, size));
    }

    private AuthService.CurrentUser participant(String token) {
        var actor = auth.current(token);
        if (!actor.roles().contains("PARTICIPANT") || actor.roles().contains("ADMIN")) {
            throw new ForbiddenException(actor.accountId());
        }
        return actor;
    }

    @Transactional(readOnly = true)
    public OrganizerApplication latest(String token) {
        var latest = requests.findLatest(participant(token).accountId())
                .orElseThrow(ApplicationNotFoundException::new);
        return conclusions.attach(List.of(latest)).getFirst();
    }

    @Transactional
    public OrganizerApplication apply(String token, OrganizerApplicationCreateRequest request) {
        var actor = participant(token);
        if (attempts.get(actor.accountId(), key -> new AtomicInteger()).incrementAndGet() > 60) {
            throw new TooManyAttemptsException();
        }
        // 与审核串行，等待审批提交后重新检查角色，避免批准同时又写入新的待审申请。
        accounts.lockAccounts(actor.accountId(), actor.accountId());
        if (participant(token).roles().contains("ORGANIZER")) {
            throw new StateConflictException("当前账号已具备组织者资格");
        }
        String statement = request.statement();
        if (statement == null || statement.isBlank() || statement.indexOf(0) >= 0
                || statement.codePointCount(0, statement.length()) > 500) {
            throw new InvalidStatementException();
        }
        return requests.save(actor.accountId(), statement.strip())
                .orElseThrow(() -> new StateConflictException("已有待审核的组织者资格申请"));
    }

    public static class StateConflictException extends RuntimeException {
        StateConflictException(String message) { super(message); }
    }

    public static class ApplicationNotFoundException extends RuntimeException {}
    public static class InvalidStatementException extends RuntimeException {}
    public static class ForbiddenException extends RuntimeException {
        public final UUID actor;
        ForbiddenException(UUID actor) { this.actor = actor; }
    }
    public static class TooManyAttemptsException extends RuntimeException {}
}
