package org.yanyuan.volunteer.application.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import io.swagger.v3.oas.annotations.media.Schema;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.TreeSet;
import java.nio.charset.StandardCharsets;

@Schema(requiredProperties = {"templateVersion", "contactSnapshot", "disclosureConsent"})
public record ApplicationCreateRequest(Integer templateVersion, JsonNode contactSnapshot, Boolean disclosureConsent,
                                       JsonNode extraFields, @Schema(hidden = true) String fingerprint) {
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static ApplicationCreateRequest fromJson(JsonNode body) {
        if (!body.isObject()) throw new IllegalArgumentException();
        var version = body.path("templateVersion");
        var consent = body.path("disclosureConsent");
        var extra = body.has("extraFields") ? body.get("extraFields") : JsonNodeFactory.instance.objectNode();
        return new ApplicationCreateRequest(version.isIntegralNumber() && version.canConvertToInt() ? version.intValue() : null,
                body.path("contactSnapshot"), consent.isBoolean() && consent.booleanValue(), extra, digest(body));
    }

    private static String digest(JsonNode body) {
        try {
            var bytes = canonical(body).toString().getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static JsonNode canonical(JsonNode node) {
        if (node.isObject()) {
            var names = new TreeSet<String>();
            node.fieldNames().forEachRemaining(names::add);
            var sorted = JsonNodeFactory.instance.objectNode();
            for (String name : names) sorted.set(name, canonical(node.get(name)));
            return sorted;
        }
        if (node.isArray()) {
            var items = JsonNodeFactory.instance.arrayNode();
            node.forEach(value -> items.add(canonical(value)));
            return items;
        }
        return node;
    }

    @Override public String toString() { return "ApplicationCreateRequest[redacted]"; }
}
