package org.yanyuan.volunteer.account.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import org.yanyuan.volunteer.account.dto.Profile;
import org.yanyuan.volunteer.account.dto.ProfileUpdateRequest;

record ProfileUpdate(Profile.Basic basic, List<String> interests, List<String> skills,
                     List<Profile.Window> availability) {
    static ProfileUpdate validate(ProfileUpdateRequest request) {
        var b = request.basic();
        if (b == null) throw invalid("basic");
        var basic = new Profile.Basic(
                required(b.studentNo(), "basic.studentNo", 64),
                required(b.name(), "basic.name", 100),
                required(b.phone(), "basic.phone", Integer.MAX_VALUE),
                required(b.className(), "basic.className", 100),
                required(b.grade(), "basic.grade", 32),
                required(b.major(), "basic.major", 120));
        return new ProfileUpdate(basic, tags(request.interests(), "interests"),
                tags(request.skills(), "skills"), windows(request.availability()));
    }

    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank() || value.indexOf(0) >= 0) throw invalid(field);
        String trimmed = value.strip();
        if (trimmed.codePointCount(0, trimmed.length()) > max) throw invalid(field);
        return trimmed;
    }

    private static List<String> tags(List<String> values, String field) {
        if (values == null) throw invalid(field);
        var tags = new LinkedHashSet<String>();
        for (int i = 0; i < values.size(); i++) {
            tags.add(required(values.get(i), field + "[" + i + "]", 100));
        }
        return List.copyOf(tags);
    }

    private static List<Profile.Window> windows(List<ProfileUpdateRequest.Window> input) {
        if (input == null) throw invalid("availability");
        var windows = new ArrayList<Profile.Window>();
        for (int i = 0; i < input.size(); i++) {
            var w = input.get(i);
            String field = "availability[" + i + "]";
            if (w == null) throw invalid(field);
            if (w.available() == null) throw invalid(field + ".available");
            Instant start = time(w.startAt(), field + ".startAt");
            Instant end = time(w.endAt(), field + ".endAt");
            if (!start.isBefore(end)) throw range(field);
            windows.add(new Profile.Window(start, end, w.available()));
        }
        windows.sort(Comparator.comparing(Profile.Window::startAt));
        for (int i = 1; i < windows.size(); i++) {
            if (windows.get(i).startAt().isBefore(windows.get(i - 1).endAt())) {
                throw range("availability");
            }
        }
        return windows;
    }

    private static Instant time(String value, String field) {
        if (value == null) throw invalid(field);
        try {
            // 按 PostgreSQL timestamptz 的微秒精度比较，避免入库后区间退化。
            var parsed = OffsetDateTime.parse(value);
            if (parsed.getYear() < 1 || parsed.getYear() > 9999) throw invalid(field);
            return parsed.toInstant().truncatedTo(ChronoUnit.MICROS);
        } catch (DateTimeParseException ex) {
            throw invalid(field);
        }
    }

    private static InvalidProfileException invalid(String field) {
        return new InvalidProfileException("FIELD_INVALID", field, "档案字段缺失或格式不正确");
    }

    private static InvalidProfileException range(String field) {
        return new InvalidProfileException("TIME_RANGE_INVALID", field, "时段起点须早于终点，且时段不能重叠");
    }
}
