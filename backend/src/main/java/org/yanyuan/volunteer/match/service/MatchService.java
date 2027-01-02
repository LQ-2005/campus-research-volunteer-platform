package org.yanyuan.volunteer.match.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AccountAccess;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.application.service.EligibilityPolicy;
import org.yanyuan.volunteer.match.dto.MatchItem;
import org.yanyuan.volunteer.match.dto.PageOfMatches;
import org.yanyuan.volunteer.match.mapper.MatchRepository;
import org.yanyuan.volunteer.match.mapper.MatchRepository.Candidate;
import org.yanyuan.volunteer.match.mapper.MatchRepository.Slot;

@Service
public class MatchService {
    private final AuthService auth;
    private final AccountAccess accounts;
    private final MatchRepository entries;

    public MatchService(AuthService auth, AccountAccess accounts, MatchRepository entries) {
        this.auth = auth;
        this.accounts = accounts;
        this.entries = entries;
    }

    // 候选与时段在同一只读快照内读取，避免并发状态变化导致过滤与计分不一致。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageOfMatches listMatches(String token, int page, int size) {
        var user = auth.current(token);
        if (!participant(user)) throw new ForbiddenException();
        if (page < 1) throw new InvalidQueryException("page");
        if (size < 1 || size > 20) throw new InvalidQueryException("size");
        // 契约要求档案不完整不报错：返回空列表并提示补全，参与资格与时段无从核对。
        if (!user.profileCompleted()) return new PageOfMatches(List.of(), page, size, 0, 0, true);
        UUID actor = user.accountId();
        var applicant = accounts.applicant(user);
        var windows = entries.availability(actor);
        var confirmed = entries.confirmed(actor);
        var now = entries.currentTime();

        var scored = new ArrayList<MatchItem>();
        for (var candidate : entries.candidates(now)) {
            // 资格硬过滤：与报名同一条策略核对，不满足的机会不出现。
            if (!EligibilityPolicy.checkEligibility(applicant, candidate.eligibility())) continue;
            var slots = entries.schedules(candidate.id());
            // 时段硬过滤：每个时段都必须与本人可用窗口相交；问卷无时段视为不受时段约束。
            if (!slots.isEmpty() && slots.stream().anyMatch(slot -> intersects(slot, windows).isEmpty())) continue;
            scored.add(new MatchItem(candidate.id(), candidate.title(), candidate.kind(), candidate.startAt(),
                    candidate.endAt(), score(slots, windows), conflict(candidate, slots, confirmed)));
        }
        // matchScore 只影响排序：分数降序，其次按开始时间与 ID 保持稳定顺序。
        scored.sort((a, b) -> {
            int byScore = Double.compare(b.matchScore(), a.matchScore());
            if (byScore != 0) return byScore;
            if (a.startAt() != null && b.startAt() != null && !a.startAt().equals(b.startAt())) {
                return a.startAt().isBefore(b.startAt()) ? -1 : 1;
            }
            return a.opportunityId().compareTo(b.opportunityId());
        });
        long total = scored.size();
        long pages = Math.ceilDiv(total, size);
        long offset = (page - 1L) * (long) size;
        var items = offset >= total ? List.<MatchItem>of()
                : scored.subList((int) offset, (int) Math.min(offset + size, total));
        return new PageOfMatches(items, page, size, total, pages, false);
    }

    /** 返回与该时段相交的可用窗口；交集计算首尾相接不算重叠。 */
    private static List<Slot> intersects(Slot slot, List<Slot> windows) {
        return windows.stream().filter(window ->
                slot.startAt().isBefore(window.endAt()) && window.startAt().isBefore(slot.endAt())).toList();
    }

    /** 可用窗口对活动时长的覆盖率，四舍五入到两位小数；无时段问卷为满分。 */
    private static double score(List<Slot> slots, List<Slot> windows) {
        if (slots.isEmpty()) return 1.0;
        long whole = 0;
        long covered = 0;
        for (var slot : slots) {
            long duration = Duration.between(slot.startAt(), slot.endAt()).toSeconds();
            whole += duration;
            long visible = 0;
            for (var window : intersects(slot, windows)) {
                long overlap = Duration.between(
                        slot.startAt().isAfter(window.startAt()) ? slot.startAt() : window.startAt(),
                        slot.endAt().isBefore(window.endAt()) ? slot.endAt() : window.endAt()).toSeconds();
                visible += Math.max(0, overlap);
            }
            covered += Math.min(visible, duration);
        }
        if (whole == 0) return 1.0;
        return Math.round(Math.min(1.0, (double) covered / whole) * 100) / 100.0;
    }

    private static MatchItem.Conflict conflict(Candidate candidate, List<Slot> slots,
                                               List<MatchRepository.ConfirmedActivity> confirmed) {
        if (slots.isEmpty()) return new MatchItem.Conflict(false, List.of(), null);
        var ids = new LinkedHashSet<UUID>();
        var titles = new ArrayList<String>();
        for (var activity : confirmed) {
            // 候选自身不参与冲突比对：已报名的活动推荐回来不应与自己冲突。
            if (activity.opportunityId().equals(candidate.id())) continue;
            boolean overlaps = slots.stream().anyMatch(slot ->
                    slot.startAt().isBefore(activity.endAt()) && activity.startAt().isBefore(slot.endAt()));
            if (overlaps && ids.add(activity.opportunityId())) titles.add("《" + activity.title() + "》");
        }
        if (ids.isEmpty()) return new MatchItem.Conflict(false, List.of(), null);
        return new MatchItem.Conflict(true, List.copyOf(ids), "与已确认活动 " + String.join("、", titles) + " 时段重叠");
    }

    private static boolean participant(AuthService.CurrentUser user) {
        return user.roles().contains("PARTICIPANT") && !user.roles().contains("ADMIN");
    }

    public static class ForbiddenException extends RuntimeException {}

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
