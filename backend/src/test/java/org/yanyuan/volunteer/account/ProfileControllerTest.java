package org.yanyuan.volunteer.account;

import static org.junit.jupiter.api.Assertions.assertThrows;
import org.yanyuan.volunteer.audit.service.AuditService;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.yanyuan.volunteer.account.controller.ProfileController;
import org.yanyuan.volunteer.account.dto.Profile;
import org.yanyuan.volunteer.account.mapper.ProfileRepository;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.account.service.ProfileService;

class ProfileControllerTest {
    private static final String PATH = "/api/v1/me/profile";
    private final UUID owner = UUID.randomUUID();
    private final AuthService auth = mock(AuthService.class);
    private final ProfileRepository profiles = mock(ProfileRepository.class);
    private final Cookie session = new Cookie("YY_SESSION", "session");
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var service = new ProfileService(auth, profiles, ProfilePhones.key());
        mvc = MockMvcBuilders.standaloneSetup(new ProfileController(service, mock(AuditService.class))).build();
    }

    private void signedIn(String role, boolean complete) {
        when(auth.current("session")).thenReturn(new AuthService.CurrentUser(
                owner, "nickname", List.of(role), "ACTIVE", complete, false, false));
    }

    @Test
    void invalidPhoneKeyIsRejectedAtStartup() {
        assertThrows(IllegalStateException.class, () -> new ProfileService(auth, profiles, "invalid!"));
        assertThrows(IllegalStateException.class, () -> new ProfileService(auth, profiles, "AQID"));
    }

    @Test
    void emptyProfileHasFourSectionsAndCannotBeRedirectedToAnotherAccount() throws Exception {
        signedIn("PARTICIPANT", false);
        mvc.perform(get(PATH).cookie(session).param("accountId", UUID.randomUUID().toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"basic":{"studentNo":"","name":"","phone":"","className":"","grade":"","major":""},
                         "interests":[],"skills":[],"availability":[],"profileCompleted":false}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
        verify(profiles).findDetails(owner);
        verifyNoMoreInteractions(profiles);
    }

    @Test
    void organizerCanReadOwnProfileWithoutExposingCipherOrNickname() throws Exception {
        signedIn("ORGANIZER", true);
        when(profiles.findDetails(owner)).thenReturn(Optional.of(new ProfileRepository.Details(
                "S01", "student", ProfilePhones.encrypt(owner), "A", "2026", "SE",
                List.of("art"), List.of("Java"))));
        when(profiles.findAvailability(owner)).thenReturn(List.of(new Profile.Window(
                Instant.parse("2027-01-01T08:00:00Z"), Instant.parse("2027-01-01T09:00:00Z"), true)));
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.basic.phone").value("13000000000"))
                .andExpect(jsonPath("$.basic.name").value("student"))
                .andExpect(jsonPath("$.interests[0]").value("art"))
                .andExpect(jsonPath("$.skills[0]").value("Java"))
                .andExpect(jsonPath("$.availability[0].available").value(true))
                .andExpect(jsonPath("$.profileCompleted").value(true))
                .andExpect(jsonPath("$.basic.phoneCipher").doesNotExist())
                .andExpect(jsonPath("$.displayName").doesNotExist());
    }

    @Test
    void missingSessionAndInsufficientRoleNeverReadProfile() throws Exception {
        when(auth.current(null)).thenThrow(new AuthService.UnauthenticatedException());
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        signedIn("ADMIN", false);
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(profiles);
    }

    @Test
    void ciphertextFromAnotherAccountFailsClosed() throws Exception {
        signedIn("PARTICIPANT", true);
        when(profiles.findDetails(owner)).thenReturn(Optional.of(new ProfileRepository.Details(
                "S01", "student", ProfilePhones.encrypt(UUID.randomUUID()), "A", "2026", "SE",
                List.of(), List.of())));
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isInternalServerError())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.basic").doesNotExist());
    }
}
