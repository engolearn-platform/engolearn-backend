package fit.iuh.engolearn.topic.dto.response;

import fit.iuh.engolearn.shared.enums.CefrLevel;
import java.time.Instant;

public record TopicHomeSummaryResponse(
        Instant asOf, String state, MyTopicPageResponse.Counts counts, CurrentTopic currentTopic) {
    public record CurrentTopic(
            String topicId,
            String titleEn,
            String titleVi,
            String coverUrl,
            CefrLevel cefrLevel,
            TopicCatalogPolicy.ProgressSummary progress,
            Item currentItem,
            Item nextItem) {}

    public record Item(String itemId, String title) {}
}
