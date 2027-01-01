package org.yanyuan.volunteer.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import org.yanyuan.volunteer.account.dto.LoginRequest;
import org.yanyuan.volunteer.account.dto.RegisterRequest;
import org.yanyuan.volunteer.account.mapper.AccountRepository;

@ExtendWith(MockitoExtension.class)
class AuthServiceLoginTest {
    @Mock
    private AccountRepository accounts;
    @Mock
    private PasswordEncoder passwords;
    @Mock
    private TransactionTemplate transactions;
    @Mock
    private SessionStore sessions;

    @Test
    void registrationNormalizesOptionalDisplayNameAndCurrentReadsLiveProfileState() {
        String email = "student@example.org";
        var blank = new RegisterRequest(email, "Example12345", "   ");
        var named = new RegisterRequest(email, "Example12345", "  昵称  ");
        assertNull(blank.displayName());
        assertEquals("昵称", named.displayName());

        var store = new SessionStore();
        var service = new AuthService(accounts, passwords, transactions, store);
        UUID id = UUID.randomUUID();
        var roles = List.of("PARTICIPANT");
        var token = store.issue(id, roles, "ACTIVE").token();
        when(accounts.findCurrentAccount(id)).thenReturn(
                Optional.of(new AccountRepository.CurrentAccount(id, null, "ACTIVE", roles, false, false, false)))
                .thenReturn(Optional.of(new AccountRepository.CurrentAccount(
                        id, named.displayName(), "ACTIVE", roles, false, false, true)));
        var before = service.current(token);
        assertNull(before.displayName());
        assertFalse(before.profileCompleted());
        var after = service.current(token);
        assertEquals("昵称", after.displayName());
        assertTrue(after.profileCompleted());
    }

    @Test
    void validCredentialsIssueUserSession() {
        UUID accountId = UUID.randomUUID();
        Instant expiresAt = Instant.now().plusSeconds(3600);
        when(accounts.findLoginAccount("student@example.org")).thenReturn(Optional.of(
                new AccountRepository.LoginAccount(accountId, "hash", "ACTIVE", List.of("PARTICIPANT"))));
        when(passwords.matches("Example12345", "hash")).thenReturn(true);
        when(sessions.issue(accountId, List.of("PARTICIPANT"), "ACTIVE"))
                .thenReturn(new SessionStore.IssuedSession("token", expiresAt));

        var service = new AuthService(accounts, passwords, transactions, sessions);
        var result = service.loginUser(new LoginRequest("Student@Example.org", "Example12345"));

        assertEquals(accountId, result.sessionInfo().accountId());
        assertEquals(List.of("PARTICIPANT"), result.sessionInfo().roles());
        assertEquals("token", result.sessionToken());
        assertEquals("USER", result.sessionInfo().entry());
    }

    @Test
    void wrongPasswordUsesGenericInvalidCredentials() {
        when(accounts.findLoginAccount("student@example.org")).thenReturn(Optional.of(
                new AccountRepository.LoginAccount(UUID.randomUUID(), "hash", "ACTIVE", List.of("PARTICIPANT"))));
        when(passwords.matches("wrong", "hash")).thenReturn(false);

        var service = new AuthService(accounts, passwords, transactions, sessions);

        var error = assertThrows(AuthService.LoginException.class,
                () -> service.loginUser(new LoginRequest("student@example.org", "wrong")));

        assertEquals("INVALID_CREDENTIALS", error.code());
        verify(sessions, never()).issue(any(), any(), any());
    }

    @Test
    void bannedAccountCannotLogin() {
        when(accounts.findLoginAccount("student@example.org")).thenReturn(Optional.of(
                new AccountRepository.LoginAccount(UUID.randomUUID(), "hash", "BANNED", List.of("PARTICIPANT"))));
        when(passwords.matches("Example12345", "hash")).thenReturn(true);

        var service = new AuthService(accounts, passwords, transactions, sessions);

        var error = assertThrows(AuthService.LoginException.class,
                () -> service.loginUser(new LoginRequest("student@example.org", "Example12345")));

        assertEquals("ACCOUNT_BANNED", error.code());
        verify(sessions, never()).issue(any(), any(), any());
    }

    @Test
    void unknownAccountCannotCreateSession() {
        when(accounts.findLoginAccount("student@example.org")).thenReturn(Optional.empty());
        var service = new AuthService(accounts, passwords, transactions, sessions);
        var error = assertThrows(AuthService.LoginException.class,
                () -> service.loginUser(new LoginRequest("student@example.org", "wrong")));
        assertEquals("INVALID_CREDENTIALS", error.code());
        verify(sessions, never()).issue(any(), any(), any());
    }

    @Test
    void administratorMustUseSeparateEntry() {
        when(accounts.findLoginAccount("student@example.org")).thenReturn(Optional.of(
                new AccountRepository.LoginAccount(UUID.randomUUID(), "hash", "ACTIVE", List.of("ADMIN"))));
        when(passwords.matches("Example12345", "hash")).thenReturn(true);
        var service = new AuthService(accounts, passwords, transactions, sessions);
        var error = assertThrows(AuthService.LoginException.class,
                () -> service.loginUser(new LoginRequest("student@example.org", "Example12345")));
        assertEquals("ADMIN_ENTRY_REQUIRED", error.code());
        verify(sessions, never()).issue(any(), any(), any());
    }

    @Test
    void ordinaryUserCannotCreateAdministratorSession() {
        when(accounts.findLoginAccount("student@example.org")).thenReturn(Optional.of(
                new AccountRepository.LoginAccount(UUID.randomUUID(), "hash", "ACTIVE", List.of("PARTICIPANT"))));
        when(passwords.matches("Example12345", "hash")).thenReturn(true);
        var service = new AuthService(accounts, passwords, transactions, sessions);
        var error = assertThrows(AuthService.LoginException.class,
                () -> service.loginAsAdministrator(new LoginRequest("student@example.org", "Example12345")));
        assertEquals("ADMIN_ENTRY_REQUIRED", error.code());
        verify(sessions, never()).issue(any(), any(), any());
    }
}
