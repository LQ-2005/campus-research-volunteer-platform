package org.yanyuan.volunteer.account.service;

import java.util.UUID;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.yanyuan.volunteer.account.mapper.AccountRepository;
import org.yanyuan.volunteer.account.mapper.OAuthIdentityRepository;

@Service
public class GitHubCallbackService {
    private final GitHubOAuthService oauth;
    private final GitHubIdentityClient github;
    private final OAuthIdentityRepository identities;
    private final AccountRepository accounts;
    private final TransactionTemplate transactions;
    private final SessionStore sessions;

    public GitHubCallbackService(GitHubOAuthService oauth, GitHubIdentityClient github,
            OAuthIdentityRepository identities, AccountRepository accounts,
            TransactionTemplate transactions, SessionStore sessions) {
        this.oauth = oauth; this.github = github; this.identities = identities;
        this.accounts = accounts; this.transactions = transactions; this.sessions = sessions;
    }

    public SessionStore.IssuedSession callback(HttpSession session, String state, String code, String error) {
        oauth.checkAvailability();
        String verifier = oauth.consumeVerifier(session, state).orElseThrow(OAuthCallbackException::failed);
        if (error != null || code == null || code.isBlank() || code.length() > 2048) throw OAuthCallbackException.failed();
        String subject = github.fetchSubject(code, verifier);
        var account = transactions.execute(status -> {
            identities.lockSubject(subject);
            var existing = identities.findActiveAccount(subject);
            UUID accountId;
            if (existing.isPresent()) {
                accountId = existing.get();
            } else {
                if (identities.hasRevokedBinding(subject)) throw OAuthCallbackException.failed();
                accountId = UUID.randomUUID();
                // 外部邮箱不作为本地登录凭据，不凭同名邮箱自动合并账号。
                accounts.insertAccount(accountId, null, null, null);
                accounts.assignParticipant(accountId);
                identities.bind(accountId, subject);
            }
            var current = accounts.findCurrentAccount(accountId).orElseThrow(OAuthCallbackException::failed);
            if (!"ACTIVE".equals(current.accountStatus()) || current.roles().contains("ADMIN"))
                throw OAuthCallbackException.failed();
            return current;
        });
        // 数据库事务成功提交后才建立平台登录会话。
        return sessions.issue(account.accountId(), account.roles(), account.accountStatus());
    }
}
