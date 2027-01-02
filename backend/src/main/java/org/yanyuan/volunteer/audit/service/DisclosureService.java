package org.yanyuan.volunteer.audit.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.audit.mapper.DisclosureRepository;
import org.yanyuan.volunteer.opportunity.service.OpportunityAccess.Rule;

@Service
public class DisclosureService {
    private static final Set<String> CONTACT = Set.of("name", "phone", "grade", "major", "className");
    private static final Set<String> OUTPUT_CONTACT = Set.of("name", "phone");
    private final DisclosureRepository disclosures;
    private final String key;
    private final Duration retention;

    public DisclosureService(DisclosureRepository disclosures, @Value("${app.application.snapshot-key}") String key,
                             @Value("${app.application.retention}") Duration retention) {
        this.disclosures = disclosures;
        this.key = key;
        this.retention = retention;
    }

    public String invalidField(JsonNode contact, JsonNode extra, List<Rule> rules) {
        if (!contact.isObject()) return "contactSnapshot";
        if (!extra.isObject()) return "extraFields";
        for (var entry : contact.properties()) {
            if (!CONTACT.contains(entry.getKey()) || !entry.getValue().isTextual()) return "contactSnapshot";
        }
        for (var entry : extra.properties()) {
            if (CONTACT.contains(entry.getKey()) || rules.stream().noneMatch(r -> r.code().equals(entry.getKey()))) {
                return "extraFields";
            }
        }
        for (var rule : rules) {
            boolean basic = CONTACT.contains(rule.code());
            JsonNode value = (basic ? contact : extra).get(rule.code());
            if (value == null && !rule.required()) continue;
            if (value == null || !valid(value, rule.type())) {
                return (basic ? "contactSnapshot." : "extraFields.") + rule.code();
            }
        }
        return null;
    }

    private boolean valid(JsonNode value, String type) {
        if ("NUMBER".equals(type)) return value.isNumber();
        if ("BOOLEAN".equals(type)) return value.isBoolean();
        if (!value.isTextual() || value.textValue().isBlank() || value.textValue().indexOf(0) >= 0) return false;
        if ("DATE".equals(type)) {
            try { LocalDate.parse(value.textValue()); }
            catch (DateTimeParseException ex) { return false; }
        }
        return true;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void grant(UUID application, int version, Instant end, List<String> scope, List<Rule> rules,
                      JsonNode contact, JsonNode extra) {
        var values = new HashMap<String, byte[]>();
        for (var rule : rules) {
            var code = rule.code();
            var value = (CONTACT.contains(code) ? contact : extra).get(code);
            if (value != null) values.put(code, encrypt(application, code, value.asText()));
        }
        disclosures.grant(application, version, end.plus(retention), scope, values);
    }

    public enum Viewer { SELF, ORGANIZER, OPERATOR }

    public record ContactView(Map<String, String> fields, boolean expired) {
        static final ContactView NONE = new ContactView(Map.of(), false);
    }

    // 按角色与阶段读取已授权的联系方式字段；保留期外或已撤销时不再解密快照。
    public ContactView contact(UUID applicationId, Viewer viewer, boolean statusConfirmed,
                               Collection<String> declaredFields, Instant now) {
        var grant = disclosures.find(applicationId);
        if (grant.isEmpty()) return ContactView.NONE;
        var disclosure = grant.get();
        boolean expired = !disclosure.retainUntil().isAfter(now);
        if (expired || disclosure.revokedAt() != null) return new ContactView(Map.of(), expired);
        if (viewer == Viewer.SELF) return new ContactView(readFields(applicationId, OUTPUT_CONTACT), false);
        if (viewer != Viewer.ORGANIZER || !statusConfirmed || !"CONFIRMED".equals(disclosure.visiblePhase())) {
            return new ContactView(Map.of(), false);
        }
        var allowed = disclosure.fields().stream().filter(declaredFields::contains).toList();
        return new ContactView(readFields(applicationId, allowed), false);
    }

    private Map<String, String> readFields(UUID applicationId, Collection<String> allowed) {
        var fields = allowed.stream().filter(OUTPUT_CONTACT::contains).distinct().toList();
        if (fields.isEmpty()) return Map.of();
        var stored = disclosures.values(applicationId, fields);
        var visible = new LinkedHashMap<String, String>();
        for (String field : fields) {
            byte[] data = stored.get(field);
            if (data != null) visible.put(field, decrypt(applicationId, field, data));
        }
        return visible;
    }

    private String decrypt(UUID application, String code, byte[] data) {
        try {
            byte[] bytes = Base64.getDecoder().decode(key);
            if (bytes.length != 32) throw new IllegalStateException("报名快照密钥配置无效");
            if (data.length <= 12) throw new IllegalStateException("报名快照密文无效");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(bytes, "AES"), new GCMParameterSpec(128, data, 0, 12));
            cipher.updateAAD((application + ":" + code).getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("无法读取报名快照", ex);
        }
    }

    private byte[] encrypt(UUID application, String code, String value) {
        try {
            byte[] bytes = Base64.getDecoder().decode(key);
            if (bytes.length != 32) throw new IllegalStateException("报名快照密钥配置无效");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(bytes, "AES"));
            cipher.updateAAD((application + ":" + code).getBytes(StandardCharsets.UTF_8));
            byte[] data = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            byte[] iv = cipher.getIV();
            if (iv.length != 12) throw new IllegalStateException();
            return ByteBuffer.allocate(iv.length + data.length).put(iv).put(data).array();
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("无法保存报名快照", ex);
        }
    }
}
