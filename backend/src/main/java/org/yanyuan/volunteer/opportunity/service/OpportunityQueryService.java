package org.yanyuan.volunteer.opportunity.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityFilter;
import org.yanyuan.volunteer.opportunity.dto.PageOfOpportunitySummaries;
import org.yanyuan.volunteer.opportunity.dto.Template.OpportunityType;
import org.yanyuan.volunteer.opportunity.mapper.OpportunityRepository;

@Service
public class OpportunityQueryService {
    private static final Pattern TIMESTAMP = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2}[Tt][0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]+)?([Zz]|[+-][0-9]{2}:[0-9]{2})");
    private final AuthService auth;
    private final OpportunityRepository opportunities;

    public OpportunityQueryService(AuthService auth, OpportunityRepository opportunities) {
        this.auth = auth;
        this.opportunities = opportunities;
    }

    // 计数与分页共享数据库快照，避免并发发布时总数和当前页不一致。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageOfOpportunitySummaries search(String token, String type, String keyword, String timeFrom,
                                             String timeTo, int page, int size) {
        auth.current(token);
        if (page < 1) throw new InvalidFilterException("page");
        if (size < 1 || size > 20) throw new InvalidFilterException("size");
        if (type != null) {
            try {
                OpportunityType.valueOf(type);
            } catch (IllegalArgumentException ex) {
                throw new InvalidFilterException("type");
            }
        }
        if (keyword != null && keyword.indexOf(0) >= 0) throw new InvalidFilterException("keyword");
        Instant from = parseTime(timeFrom, "timeFrom");
        Instant to = parseTime(timeTo, "timeTo");
        if (from != null && to != null && from.isAfter(to)) throw new InvalidRangeException();
        var filter = new OpportunityFilter(type, keyword == null ? "" : keyword.strip(), from, to, page, size);
        return opportunities.search(filter);
    }

    private static Instant parseTime(String value, String field) {
        if (value == null) return null;
        if (!TIMESTAMP.matcher(value).matches()) throw new InvalidFilterException(field);
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ex) {
            throw new InvalidFilterException(field);
        }
    }

    public static class InvalidFilterException extends RuntimeException {
        private final String field;
        InvalidFilterException(String field) { this.field = field; }
        public String field() { return field; }
    }

    public static class InvalidRangeException extends RuntimeException {}
}
