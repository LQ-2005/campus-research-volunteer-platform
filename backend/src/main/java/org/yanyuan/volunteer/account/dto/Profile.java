package org.yanyuan.volunteer.account.dto;

import java.time.Instant;
import java.util.List;

public record Profile(Basic basic, List<String> interests, List<String> skills,
                      List<Window> availability, boolean profileCompleted) {
    public record Basic(String studentNo, String name, String phone, String className, String grade, String major) {
        @Override public String toString() { return "Basic[redacted]"; }
    }

    public record Window(Instant startAt, Instant endAt, boolean available) {}

    public static Profile empty() {
        return new Profile(new Basic("", "", "", "", "", ""), List.of(), List.of(), List.of(), false);
    }
}
