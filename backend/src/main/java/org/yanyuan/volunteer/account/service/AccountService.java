package org.yanyuan.volunteer.account.service;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.mapper.AccountRepository;
import org.yanyuan.volunteer.account.mapper.ProfileRepository;

@Service
public class AccountService implements AccountAccess {
    private final AccountRepository accounts;
    private final AuthService auth;
    private final ProfileRepository profiles;

    public AccountService(AccountRepository accounts, AuthService auth, ProfileRepository profiles) {
        this.accounts = accounts;
        this.auth = auth;
        this.profiles = profiles;
    }

    @Override
    public boolean matchesAudience(UUID accountId, List<String> grades, List<String> majors) {
        if (grades.isEmpty() && majors.isEmpty()) return true;
        return profiles.matchesAudience(accountId, grades, majors);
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
