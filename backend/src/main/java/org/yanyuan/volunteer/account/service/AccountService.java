package org.yanyuan.volunteer.account.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.mapper.AccountRepository;

@Service
public class AccountService {
    private final AccountRepository accounts;

    public AccountService(AccountRepository accounts) {
        this.accounts = accounts;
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
