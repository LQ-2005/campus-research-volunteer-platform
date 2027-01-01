package org.yanyuan.volunteer.governance.service;

import java.util.List;
import org.springframework.stereotype.Service;
import org.yanyuan.volunteer.account.dto.OrganizerApplication;
import org.yanyuan.volunteer.account.service.ReviewConclusions;
import org.yanyuan.volunteer.governance.mapper.DecisionRepository;

@Service
public class ReviewConclusionService implements ReviewConclusions {
    private final DecisionRepository decisions;

    public ReviewConclusionService(DecisionRepository decisions) {
        this.decisions = decisions;
    }

    @Override
    public List<OrganizerApplication> attach(List<OrganizerApplication> items) {
        var ids = items.stream().filter(item -> item.reviewedAt() != null)
                .map(OrganizerApplication::applicationId).toList();
        if (ids.isEmpty()) return items;
        var results = decisions.conclusions(ids);
        return items.stream().map(item -> item.withConclusion(results.get(item.applicationId()))).toList();
    }
}
