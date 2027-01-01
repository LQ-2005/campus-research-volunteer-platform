package org.yanyuan.volunteer.account.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.mapper.AccountRepository;

@Service
public class AccountService implements AccountAccess {
    private final AccountRepository accounts;
    private final AuthService auth;

    public AccountService(AccountRepository accounts, AuthService auth) {
        this.accounts = accounts;
        this.auth = auth;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Publisher lockPublisher(String token) {
        var id = auth.current(token).accountId();
        accounts.lockAccounts(id, id);
        var roles = auth.current(token).roles();
        return new Publisher(id, roles.contains("ORGANIZER") && !roles.contains("ADMIN"));
    }

    @Transactional
    public NotificationPreference updateNotificationPreferences(UUID accountId, boolean enabled) {
        // 锁内复核，避免验证状态在检查与保存之间发生变化。
        boolean verified = accounts.lockEmailVerification(accountId)
                .orElseThrow(AuthService.UnauthenticatedException::new);
        if (enabled && !verified) {
            throw new EmailNotVerifiedException();
        }
        accounts.setMailEnabled(accountId, enabled);
        return new NotificationPreference(enabled, null, verified);
    }

    public record NotificationPreference(boolean mailEnabled, String mailAddress, boolean emailVerified) {}

    public static class EmailNotVerifiedException extends RuntimeException {}
}
