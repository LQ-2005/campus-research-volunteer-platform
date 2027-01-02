package org.yanyuan.volunteer.opportunity.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.yanyuan.volunteer.account.service.AccountAccess;
import org.yanyuan.volunteer.opportunity.mapper.SurveyEntryRepository;

@Service
public class SurveyEntryVisibility {
    private static final Set<String> DIMENSIONS = Set.of("grades", "majors");
    private final SurveyEntryRepository entries;
    private final AccountAccess accounts;
    private final ObjectReader audienceReader;

    public SurveyEntryVisibility(SurveyEntryRepository entries, AccountAccess accounts, ObjectMapper json) {
        this.entries = entries;
        this.accounts = accounts;
        this.audienceReader = json.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    }

    public boolean visible(UUID opportunityId, UUID viewerId) {
        var entry = entries.findByOpportunity(opportunityId);
        if (entry.isEmpty()) return false;
        List<String> grades;
        List<String> majors;
        try {
            var uri = URI.create(entry.get().url());
            if (uri.getHost() == null || !("https".equalsIgnoreCase(uri.getScheme())
                    || "http".equalsIgnoreCase(uri.getScheme()))) return false;
            JsonNode audience = audienceReader.readTree(entry.get().audience());
            if (audience == null || !audience.isObject()) return false;
            var keys = audience.fieldNames();
            while (keys.hasNext()) {
                if (!DIMENSIONS.contains(keys.next())) return false;
            }
            grades = values(audience.path("grades"));
            majors = values(audience.path("majors"));
        } catch (JsonProcessingException | IllegalArgumentException ex) {
            // 配置损坏时不扩大可见范围，也不记录可能包含外部地址的异常消息。
            return false;
        }
        return accounts.matchesAudience(viewerId, grades, majors);
    }

    private static List<String> values(JsonNode node) {
        if (node.isMissingNode()) return List.of();
        if (!node.isArray()) throw new IllegalArgumentException();
        var values = new ArrayList<String>();
        for (var item : node) {
            if (!item.isTextual() || item.textValue().isBlank()) throw new IllegalArgumentException();
            values.add(item.textValue());
        }
        return values;
    }
}
