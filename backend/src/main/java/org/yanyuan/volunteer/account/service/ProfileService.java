package org.yanyuan.volunteer.account.service;

import org.slf4j.LoggerFactory;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.dto.Profile;
import org.yanyuan.volunteer.account.dto.ProfileUpdateRequest;
import org.yanyuan.volunteer.account.mapper.ProfileRepository;

@Service
public class ProfileService {
    private final AuthService auth;
    private final ProfileRepository profiles;
    private final String phoneKey;
    private final Cache<UUID, AtomicInteger> updates = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public ProfileService(AuthService auth, ProfileRepository profiles,
                          @Value("${app.profile.phone-key:}") String phoneKey) {
        this.auth = auth;
        this.profiles = profiles;
        this.phoneKey = phoneKey;
        if (phoneKey.isBlank()) {
            LoggerFactory.getLogger(ProfileService.class).warn(
                    "未配置 PROFILE_PHONE_KEY，保存档案或读取已有手机号前请配置密钥并重启服务");
        } else {
            key(); // 启动时检查已配置密钥的格式和长度
        }
    }

    // 完整度、基础信息和时段必须来自同一份快照。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Profile getProfile(String sessionToken) {
        return load(requireParticipant(sessionToken));
    }

    @Transactional
    public Profile updateProfile(String sessionToken, ProfileUpdateRequest request) {
        UUID id = requireParticipant(sessionToken).accountId();
        if (updates.get(id, key -> new AtomicInteger()).incrementAndGet() > 60) {
            throw new TooManyUpdatesException();
        }
        if (!profiles.lockAccount(id)) {
            auth.logout(sessionToken);
            throw new AuthService.UnauthenticatedException();
        }
        var data = ProfileUpdate.validate(request);
        profiles.saveBasic(id, data.basic(), encryptPhone(id, data.basic().phone()));
        profiles.replaceTags(id, data.interests(), data.skills());
        profiles.replaceAvailability(id, data.availability());
        // 写后重查角色和完整度，权限失效或回读失败时整笔回滚。
        return load(requireParticipant(sessionToken));
    }

    private AuthService.CurrentUser requireParticipant(String sessionToken) {
        var actor = auth.current(sessionToken);
        if (!actor.roles().contains("PARTICIPANT") && !actor.roles().contains("ORGANIZER")) {
            throw new ForbiddenException(actor.accountId());
        }
        return actor;
    }

    private Profile load(AuthService.CurrentUser actor) {
        UUID id = actor.accountId();
        return profiles.findDetails(id).map(row -> {
            var basic = new Profile.Basic(row.studentNo(), row.name(), readPhone(id, row.phoneCipher()),
                    row.className(), row.grade(), row.major());
            return new Profile(basic, row.interests(), row.skills(), profiles.findAvailability(id),
                    actor.profileCompleted());
        }).orElseGet(Profile::empty);
    }

    // phone_cipher = 12 字节随机 IV + 密文 + 16 字节认证标签，绑定所属账号。
    private byte[] encryptPhone(UUID id, String phone) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            cipher.updateAAD(id.toString().getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal(phone.getBytes(StandardCharsets.UTF_8));
            byte[] iv = cipher.getIV();
            if (iv.length != 12) throw new IllegalStateException();
            return ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("无法保存档案联系方式", ex);
        }
    }

    private SecretKeySpec key() {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(phoneKey);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("PROFILE_PHONE_KEY 需要有效的 Base64 编码");
        }
        if (key.length != 32) throw new IllegalStateException("PROFILE_PHONE_KEY 解码后必须为 32 字节");
        return new SecretKeySpec(key, "AES");
    }

    private String readPhone(UUID id, byte[] stored) {
        if (stored == null) return "";
        try {
            if (stored.length <= 28) throw new IllegalStateException();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(),
                    new GCMParameterSpec(128, stored, 0, 12));
            cipher.updateAAD(id.toString().getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(stored, 12, stored.length - 12), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("无法读取档案联系方式", ex);
        }
    }

    public static class TooManyUpdatesException extends RuntimeException {}
    public static class ForbiddenException extends RuntimeException {
        public final UUID actor;
        ForbiddenException(UUID actor) { this.actor = actor; }
    }
}
