package fit.iuh.engolearn.grammar.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import fit.iuh.engolearn.grammar.model.*;
import fit.iuh.engolearn.grammar.model.enums.*;
import fit.iuh.engolearn.grammar.model.vo.GrammarLessonContentVo;
import fit.iuh.engolearn.grammar.repository.GrammarLearnerRepository;
import fit.iuh.engolearn.grammar.service.impl.GrammarLearnerServiceImpl;
import fit.iuh.engolearn.shared.security.CurrentUserProvider;
import fit.iuh.engolearn.user.contract.UserLevelLookup;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class GrammarHomeSummaryServiceTest {
    private final GrammarLearnerRepository repository = mock(GrammarLearnerRepository.class);
    private final CurrentUserProvider users = mock(CurrentUserProvider.class);
    private final UserLevelLookup levels = mock(UserLevelLookup.class);
    private final GrammarHomeSummaryService service = new GrammarLearnerServiceImpl(repository, users, levels);

    @Test
    void countsPublishedLessonsAndSelectsNextWithoutMaterializingPendingCompletion() {
        when(users.requireCurrentUserId()).thenReturn("owner");
        var first = lesson("first", 1, GrammarStatus.PUBLISHED);
        var next = lesson("next", 2, GrammarStatus.PUBLISHED);
        var archived = lesson("archived", 3, GrammarStatus.ARCHIVED);
        var topic = GrammarTopic.builder()
                .id("topic")
                .level(GrammarLevel.A1)
                .titleEn("Present Simple")
                .lessons(List.of(first, next, archived))
                .build();
        when(repository.findPublishedTopics()).thenReturn(List.of(topic));
        when(repository.findPublishedTopic("topic")).thenReturn(Optional.of(topic));
        var pending = GrammarLessonProgress.builder()
                .userId("owner")
                .topicId("topic")
                .lessonId("first")
                .status(GrammarLearningStatus.IN_PROGRESS)
                .pendingCompletionAt(Instant.now())
                .lastScore(4)
                .bestScore(4)
                .build();
        var hidden = GrammarLessonProgress.builder()
                .userId("owner")
                .topicId("topic")
                .lessonId("archived")
                .status(GrammarLearningStatus.COMPLETED)
                .bestScore(5)
                .build();
        when(repository.findProgress("owner")).thenReturn(List.of(pending, hidden));
        var result = service.homeSummary();
        assertThat(result.counts().completedLessons()).isEqualTo(1);
        assertThat(result.counts().inProgressLessons()).isZero();
        assertThat(result.currentTopic().totalLessons()).isEqualTo(2);
        assertThat(result.currentTopic().lesson().lessonId()).isEqualTo("next");
        assertThat(result.currentTopic().lesson().lastScore()).isNull();
        assertThat(result.currentTopic().lesson().bestScore()).isNull();
        assertThat(pending.getStatus()).isEqualTo(GrammarLearningStatus.IN_PROGRESS);
        verify(repository, never()).saveProgress(any());
        verify(repository, never()).insertUnlock(any());
        verify(repository, never()).transactForLearner(anyString(), any());
    }

    @Test
    void inaccessibleTopicIsCountedButNeverOfferedForContinuation() {
        when(users.requireCurrentUserId()).thenReturn("owner");
        var topic = GrammarTopic.builder()
                .id("high")
                .level(GrammarLevel.B2)
                .lessons(List.of(lesson("lesson", 1, GrammarStatus.PUBLISHED)))
                .build();
        when(repository.findPublishedTopics()).thenReturn(List.of(topic));
        when(repository.findProgress("owner"))
                .thenReturn(List.of(GrammarLessonProgress.builder()
                        .userId("owner")
                        .topicId("high")
                        .lessonId("lesson")
                        .status(GrammarLearningStatus.IN_PROGRESS)
                        .build()));
        assertThat(service.homeSummary().currentTopic()).isNull();
        verify(repository, never()).findPublishedTopic(anyString());
    }

    private GrammarLesson lesson(String id, int order, GrammarStatus status) {
        return GrammarLesson.builder()
                .id(id)
                .order(order)
                .status(status)
                .published(
                        GrammarLessonContentVo.builder().titleEn(id).titleVi(id).build())
                .build();
    }
}
