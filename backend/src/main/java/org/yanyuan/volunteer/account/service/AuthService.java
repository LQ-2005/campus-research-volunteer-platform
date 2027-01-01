package org.yanyuan.volunteer.account.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.yanyuan.volunteer.account.dto.RegisterRequest;
import org.yanyuan.volunteer.account.dto.LoginRequest;
import org.yanyuan.volunteer.account.mapper.AccountRepository;

@Service
public class AuthService {
    private final AccountRepository accounts;
    private final PasswordEncoder passwords;
    private final TransactionTemplate transactions;
    private final SessionStore sessions;

    public AuthService(AccountRepository accounts, PasswordEncoder passwords,
                       TransactionTemplate transactions, SessionStore sessions) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.transactions = transactions;
        this.sessions = sessions;
    }

    public Optional<Me> register(RegisterRequest request) {
        // 密码摘要计算在事务外完成，避免计算期间占用数据库连接。
        String hash = passwords.encode(request.password());
        UUID id = UUID.randomUUID();
        return transactions.execute(status -> {
            if (!accounts.insertAccount(id, request.accountName(), hash, request.displayName())) {
                return Optional.empty();
            }
            accounts.assignParticipant(id);
            return Optional.of(new Me(id, "ACTIVE", List.of("PARTICIPANT"), false));
        });
    }

    public LoginResult loginUser(LoginRequest request) {
        return login(request, false);
    }

    public LoginResult loginAsAdministrator(LoginRequest request) {
        return login(request, true);
    }

    private LoginResult login(LoginRequest request, boolean administratorEntry) {
        var account = accounts.findLoginAccount(request.accountName());
        if (account.isEmpty()) {
            throw LoginException.invalidCredentials();
        }

        var credentials = account.get();
        if (credentials.passwordHash() == null
                || !passwords.matches(request.password(), credentials.passwordHash())) {
            throw LoginException.invalidCredentials();
        }
        if ("BANNED".equals(credentials.accountStatus())) {
            throw new LoginException("ACCOUNT_BANNED");
        }
        if (credentials.roles().contains("ADMIN") != administratorEntry) {
            throw new LoginException("ADMIN_ENTRY_REQUIRED");
        }

        var issued = sessions.issue(credentials.accountId(), credentials.roles(), credentials.accountStatus());
        return new LoginResult(
                issued.token(),
                new SessionInfo(credentials.accountId(), credentials.roles(),
                        credentials.accountStatus(), administratorEntry ? "ADMIN" : "USER", issued.expiresAt()));
    }

    public void logout(String sessionToken) {
        sessions.revoke(sessionToken);
    }

    public CurrentUser current(String sessionToken) {
        return current(sessionToken, requireSession(sessionToken));
    }

    public boolean isAdministrator(String sessionToken) {
        var session = requireSession(sessionToken);
        var actor = current(sessionToken, session);
        // 仅运营入口能签发含 ADMIN 的会话；登录后授予角色不能升级旧会话。
        return session.roles().contains("ADMIN") && actor.roles().contains("ADMIN");
    }

    private SessionStore.Session requireSession(String token) {
        return sessions.find(token).orElseThrow(UnauthenticatedException::new);
    }

    private CurrentUser current(String sessionToken, SessionStore.Session session) {
        var account = accounts.findCurrentAccount(session.accountId());
        if (account.isEmpty() || !"ACTIVE".equals(account.get().accountStatus())) {
            sessions.revoke(sessionToken);
            throw new UnauthenticatedException();
        }
        var current = account.get();
        // 不以邮箱或档案真实姓名替代昵称。
        return new CurrentUser(current.accountId(), current.displayName(), current.roles(), current.accountStatus(),
                current.profileCompleted(), current.emailVerified(), current.mailNotificationEnabled());
    }

    public record CurrentUser(UUID accountId,
                              @com.fasterxml.jackson.annotation.JsonInclude(
                                      com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                              String displayName,
                              List<String> roles, String accountStatus, boolean profileCompleted,
                              boolean emailVerified, boolean mailNotificationEnabled) {}

    public static class UnauthenticatedException extends RuntimeException {}

    public record Me(UUID accountId, String accountStatus, List<String> roles, boolean profileCompleted) {}

    public record SessionInfo(UUID accountId, List<String> roles, String accountStatus,
                              String entry, java.time.Instant expiresAt) {}

    public record LoginResult(String sessionToken, SessionInfo sessionInfo) {}

    public static class LoginException extends RuntimeException {
        private final String code;

        public LoginException(String code) {
            super(code);
            this.code = code;
        }

        public String code() {
            return code;
        }

        public static LoginException invalidCredentials() {
            return new LoginException("INVALID_CREDENTIALS");
        }
    }
}
