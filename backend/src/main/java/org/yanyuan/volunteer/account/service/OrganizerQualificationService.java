package org.yanyuan.volunteer.account.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.dto.OrganizerApplication;
import org.yanyuan.volunteer.account.dto.OrganizerApplicationCreateRequest;
import org.yanyuan.volunteer.account.dto.PageOfOrganizerApplications;
import org.yanyuan.volunteer.account.mapper.OrganizerRequestRepository;

@Service
public class OrganizerQualificationService implements QualificationAccess {
    private final AuthService auth;
    private final OrganizerRequestRepository requests;
    private final Cache<UUID, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public OrganizerQualificationService(AuthService auth, OrganizerRequestRepository requests) {
        this.auth = auth;
        this.requests = requests;
    }

    @Override
    public PageOfOrganizerApplications listApplications(String status, int page, int size) {
        long total = requests.count(status);
        long offset = (page - 1L) * size;
        var items = requests.findPage(status, size, offset);
        return new PageOfOrganizerApplications(items, page, size, total, Math.ceilDiv(total, size));
    }

    private AuthService.CurrentUser participant(String token) {
        var actor = auth.current(token);
        if (!actor.roles().contains("PARTICIPANT") || actor.roles().contains("ADMIN")) {
            throw new ForbiddenException();
        }
        return actor;
    }

    @Transactional(readOnly = true)
    public OrganizerApplication latest(String token) {
        return requests.findLatest(participant(token).accountId())
                .orElseThrow(ApplicationNotFoundException::new);
    }

    @Transactional
    public OrganizerApplication apply(String token, OrganizerApplicationCreateRequest request) {
        var actor = participant(token);
        if (attempts.get(actor.accountId(), key -> new AtomicInteger()).incrementAndGet() > 60) {
            throw new TooManyAttemptsException();
        }
        if (actor.roles().contains("ORGANIZER")) {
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
    public static class ForbiddenException extends RuntimeException {}
    public static class TooManyAttemptsException extends RuntimeException {}
}
