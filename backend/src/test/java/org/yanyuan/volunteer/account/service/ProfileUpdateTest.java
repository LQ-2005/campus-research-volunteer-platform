package org.yanyuan.volunteer.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.yanyuan.volunteer.account.dto.Profile;
import org.yanyuan.volunteer.account.dto.ProfileUpdateRequest;

class ProfileUpdateTest {
    @Test
    void trimsAndDeduplicatesTagsAndNormalizesAvailability() {
        var request = new ProfileUpdateRequest(
                new Profile.Basic(" S01 ", " Name ", " 13000000000 ", " Class ", " 2026 ", " Major "),
                List.of(" art ", "art"), List.of(" Java "),
                List.of(new ProfileUpdateRequest.Window("2027-01-01T09:00:00.000000900Z",
                        "2027-01-01T10:00:00Z", true)));

        var actual = ProfileUpdate.validate(request);

        assertEquals("S01", actual.basic().studentNo());
        assertEquals("13000000000", actual.basic().phone());
        assertEquals(List.of("art"), actual.interests());
        assertEquals(List.of("Java"), actual.skills());
        assertEquals(java.time.Instant.parse("2027-01-01T09:00:00Z"),
                actual.availability().getFirst().startAt());
    }

    @Test
    void rejectsMissingRequiredData() {
        var request = new ProfileUpdateRequest(
                new Profile.Basic("S01", "Name", "13000000000", "Class", "2026", "Major"),
                null, List.of(), List.of());

        var error = assertThrows(InvalidProfileException.class, () -> ProfileUpdate.validate(request));

        assertEquals("FIELD_INVALID", error.code());
        assertEquals("interests", error.field());
    }

    @Test
    void rejectsOverlappingOrReversedAvailability() {
        var overlap = new ProfileUpdateRequest(
                new Profile.Basic("S01", "Name", "13000000000", "Class", "2026", "Major"),
                List.of(), List.of(), List.of(
                new ProfileUpdateRequest.Window("2027-01-01T08:00:00Z", "2027-01-01T10:00:00Z", true),
                new ProfileUpdateRequest.Window("2027-01-01T09:00:00Z", "2027-01-01T11:00:00Z", false)));

        var error = assertThrows(InvalidProfileException.class, () -> ProfileUpdate.validate(overlap));

        assertEquals("TIME_RANGE_INVALID", error.code());
    }
}
