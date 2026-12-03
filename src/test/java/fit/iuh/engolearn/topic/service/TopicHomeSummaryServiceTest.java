package fit.iuh.engolearn.topic.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import fit.iuh.engolearn.shared.security.CurrentUserProvider;
import fit.iuh.engolearn.topic.dto.response.*;
import fit.iuh.engolearn.topic.service.impl.TopicHomeSummaryServiceImpl;
import java.util.List;
import org.junit.jupiter.api.Test;

class TopicHomeSummaryServiceTest {
    private final CurrentUserProvider users = mock(CurrentUserProvider.class);
    private final TopicLearnerCatalogService catalog = mock(TopicLearnerCatalogService.class);
    private final TopicHomeSummaryService service = new TopicHomeSummaryServiceImpl(users, catalog);

    @Test
    void summarySelectsCurrentNormalLearningItemRatherThanRetryOrNext() {
        when(users.requireCurrentUserId()).thenReturn("owner");
        when(catalog.mine("owner", "IN_PROGRESS", 1, null))
                .thenReturn(new MyTopicPageResponse(
                        List.of(TopicSummaryResponse.builder().topicId("topic").build()),
                        1,
                        new MyTopicPageResponse.Counts(1, 3),
                        null,
                        false));
        var yes = new TopicCatalogPolicy.Availability(true, null);
        var no = new TopicCatalogPolicy.Availability(false, "DENIED");
        var current = TopicItemSummaryResponse.builder()
                .topicItemId("current")
                .title("Current")
                .learningStatus("IN_PROGRESS")
                .learningAttempt(new TopicCatalogPolicy.AttemptReference("a", null))
                .actions(new TopicCatalogPolicy.ItemActions(no, yes, no, no, no, no))
                .build();
        var next = TopicItemSummaryResponse.builder()
                .topicItemId("next")
                .learningStatus("NOT_STARTED")
                .actions(new TopicCatalogPolicy.ItemActions(yes, no, no, no, no, no))
                .build();
        when(catalog.detail("owner", "topic"))
                .thenReturn(TopicDetailResponse.builder()
                        .topicId("topic")
                        .items(List.of(current, next))
                        .progress(new TopicCatalogPolicy.ProgressSummary("IN_PROGRESS", 1, 4, 25))
                        .build());
        var result = service.summary();
        assertThat(result.currentTopic().currentItem().itemId()).isEqualTo("current");
        assertThat(result.currentTopic().nextItem()).isNull();
        assertThat(result.counts().completed()).isEqualTo(3);
        verify(catalog).mine("owner", "IN_PROGRESS", 1, null);
        verify(catalog).detail("owner", "topic");
        verifyNoMoreInteractions(catalog);
    }

    @Test
    void providerFailureIsNotConvertedToEmpty() {
        when(users.requireCurrentUserId()).thenReturn("owner");
        when(catalog.mine("owner", "IN_PROGRESS", 1, null)).thenThrow(new IllegalStateException("database"));
        assertThatThrownBy(service::summary).isInstanceOf(IllegalStateException.class);
    }
}
