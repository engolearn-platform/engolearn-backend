package fit.iuh.engolearn.topic.service.impl;

import fit.iuh.engolearn.shared.security.CurrentUserProvider;
import fit.iuh.engolearn.topic.dto.response.TopicHomeSummaryResponse;
import fit.iuh.engolearn.topic.dto.response.TopicHomeSummaryResponse.CurrentTopic;
import fit.iuh.engolearn.topic.dto.response.TopicHomeSummaryResponse.Item;
import fit.iuh.engolearn.topic.service.TopicHomeSummaryService;
import fit.iuh.engolearn.topic.service.TopicLearnerCatalogService;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TopicHomeSummaryServiceImpl implements TopicHomeSummaryService {
    private final CurrentUserProvider users;
    private final TopicLearnerCatalogService catalog;

    @Override
    @PreAuthorize("hasRole('USER')")
    public TopicHomeSummaryResponse summary() {
        String owner = users.requireCurrentUserId();
        Instant asOf = Instant.now();
        var page = catalog.mine(owner, "IN_PROGRESS", 1, null);
        if (page.items().isEmpty()) {
            return new TopicHomeSummaryResponse(asOf, "NO_CURRENT_LEARNING", page.counts(), null);
        }
        var detail = catalog.detail(owner, page.items().getFirst().getTopicId());
        var current = detail.getItems().stream()
                .filter(item -> item.getLearningAttempt() != null
                        && item.getActions() != null
                        && item.getActions().continueAction().allowed())
                .findFirst()
                .map(item -> new Item(item.getTopicItemId(), item.getTitle()))
                .orElse(null);
        var next = current != null
                ? null
                : detail.getItems().stream()
                        .filter(item -> "NOT_STARTED".equals(item.getLearningStatus())
                                && item.getActions() != null
                                && item.getActions().start().allowed())
                        .findFirst()
                        .map(item -> new Item(item.getTopicItemId(), item.getTitle()))
                        .orElse(null);
        return new TopicHomeSummaryResponse(
                asOf,
                "AVAILABLE",
                page.counts(),
                new CurrentTopic(
                        detail.getTopicId(),
                        detail.getTitleEn(),
                        detail.getTitleVi(),
                        detail.getCoverUrl(),
                        detail.getCefrLevel(),
                        detail.getProgress(),
                        current,
                        next));
    }
}
