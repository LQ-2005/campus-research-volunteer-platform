package org.yanyuan.volunteer.governance.service;

import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.dto.PageOfOrganizerApplications;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.account.service.QualificationAccess;

@Service
public class OrganizerReviewService {
    private static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED");
    private final AuthService auth;
    private final QualificationAccess qualifications;

    public OrganizerReviewService(AuthService auth, QualificationAccess qualifications) {
        this.auth = auth;
        this.qualifications = qualifications;
    }

    // 总数与当前页使用同一快照，避免并发提交造成分页信息不一致。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageOfOrganizerApplications list(String token, String status, int page, int size) {
        if (!auth.isAdministrator(token)) throw new ForbiddenException();
        if (status != null && !STATUSES.contains(status)) throw new InvalidQueryException("status");
        if (page < 1) throw new InvalidQueryException("page");
        if (size < 1 || size > 20) throw new InvalidQueryException("size");
        return qualifications.listApplications(status, page, size);
    }

    public static class ForbiddenException extends RuntimeException {}

    public static class InvalidQueryException extends RuntimeException {
        private final String field;

        InvalidQueryException(String field) {
            this.field = field;
        }

        public String field() { return field; }
    }
}
