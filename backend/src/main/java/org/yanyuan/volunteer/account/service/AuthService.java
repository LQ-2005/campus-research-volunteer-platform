package org.yanyuan.volunteer.account.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.yanyuan.volunteer.account.dto.RegisterRequest;
import org.yanyuan.volunteer.account.mapper.AccountRepository;

@Service
public class AuthService {
    private final AccountRepository accounts;
    private final PasswordEncoder passwords;
    private final TransactionTemplate transactions;

    public AuthService(AccountRepository accounts, PasswordEncoder passwords, TransactionTemplate transactions) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.transactions = transactions;
    }

    public Optional<Me> register(RegisterRequest request) {
        // 密码摘要计算在事务外完成，避免计算期间占用数据库连接。
        String hash = passwords.encode(request.password());
        UUID id = UUID.randomUUID();
        return transactions.execute(status -> {
            if (!accounts.insertAccount(id, request.accountName(), hash)) {
                return Optional.empty();
            }
            accounts.assignParticipant(id);
            return Optional.of(new Me(id, "ACTIVE", List.of("PARTICIPANT"), false));
        });
    }

    public record Me(UUID accountId, String accountStatus, List<String> roles, boolean profileCompleted) {}
}
