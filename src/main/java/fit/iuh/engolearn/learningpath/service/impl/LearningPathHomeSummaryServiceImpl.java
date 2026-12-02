package fit.iuh.engolearn.learningpath.service.impl;

import fit.iuh.engolearn.assessment.contract.AssessmentResults;
import fit.iuh.engolearn.learningpath.dto.response.LearningPathHomeSummaryResponse;
import fit.iuh.engolearn.learningpath.dto.response.LearningPathHomeSummaryResponse.*;
import fit.iuh.engolearn.learningpath.model.LearningPath;
import fit.iuh.engolearn.learningpath.model.enums.LearningPathStatus;
import fit.iuh.engolearn.learningpath.model.vo.LearningPathDayAvailability;
import fit.iuh.engolearn.learningpath.repository.LearningPathRepository;
import fit.iuh.engolearn.learningpath.service.LearningPathHomeSummaryService;
import fit.iuh.engolearn.learningpath.service.LearningPathRecommendationService;
import fit.iuh.engolearn.shared.security.CurrentUserProvider;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class LearningPathHomeSummaryServiceImpl implements LearningPathHomeSummaryService {
    private final CurrentUserProvider users;
    private final LearningPathRepository paths;
    private final AssessmentResults assessments;
    private final LearningPathRecommendationService recommendations;
    private final Clock clock;

    @Override
    @PreAuthorize("hasRole('USER')")
    public LearningPathHomeSummaryResponse summary() {
        String owner = users.requireCurrentUserId();
        var now = clock.instant();
        var active = paths.findByUserIdAndActiveTrue(owner).stream()
                .filter(path -> path.getStatus() == LearningPathStatus.NOT_STARTED
                        || path.getStatus() == LearningPathStatus.IN_PROGRESS)
                .sorted(Comparator.comparing(
                                LearningPath::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(LearningPath::getId, Comparator.reverseOrder()))
                .toList();
        var counts = new Counts(
                active.size(),
                paths.countByUserIdAndStatus(owner, "COMPLETED"),
                paths.countByUserIdAndStatus(owner, "CANCELLED"));
        if (!active.isEmpty()) {
            var path = active.getFirst();
            var progress = path.getProgress();
            boolean canPractice = path.getWeeks() != null
                    && path.getWeeks().stream()
                            .filter(week -> java.util.Objects.equals(week.getWeekNo(), path.getCurrentWeekNo())
                                    && week.getDays() != null)
                            .anyMatch(week -> week.getDays().stream()
                                    .anyMatch(day -> LearningPathDayAvailability.available(path, week, day, now)));
            var skills = path.getMicroSkills() == null
                    ? List.<String>of()
                    : path.getMicroSkills().stream()
                            .map(skill -> skill.getMicroSkill())
                            .filter(java.util.Objects::nonNull)
                            .distinct()
                            .toList();
            return new LearningPathHomeSummaryResponse(
                    now,
                    "AVAILABLE",
                    counts,
                    new CurrentPath(
                            path.getId(),
                            path.getLevel(),
                            path.getStatus().name(),
                            skills,
                            path.getCurrentWeekNo(),
                            path.getConfig() == null ? null : path.getConfig().getDurationWeeks(),
                            progress == null ? null : progress.getAssigned(),
                            progress == null ? null : progress.getAnswered(),
                            progress == null ? null : progress.getCorrect(),
                            canPractice),
                    null);
        }
        var source = assessments.latest(owner);
        if (source.isEmpty()) {
            String state = counts.completed() + counts.cancelled() > 0 ? "PAST_PATHS_ONLY" : "ASSESSMENT_REQUIRED";
            return new LearningPathHomeSummaryResponse(
                    now,
                    state,
                    counts,
                    null,
                    new Suggestion(
                            null, null, null, state.equals("PAST_PATHS_ONLY") ? "VIEW_PATHS" : "OPEN_ASSESSMENT"));
        }
        var result = recommendations.recommendForAssessment(owner, source.get().attemptId());
        String state =
                switch (result.state()) {
                    case AVAILABLE -> "RECOMMENDATION_AVAILABLE";
                    case ALREADY_CREATED -> "PAST_PATHS_ONLY";
                    case NO_WEAK_SKILLS -> "NO_WEAK_SKILLS";
                    case NO_ELIGIBLE_SKILLS -> "NO_ELIGIBLE_SKILLS";
                };
        String action =
                switch (result.state()) {
                    case AVAILABLE -> "VIEW_RECOMMENDATION";
                    case ALREADY_CREATED -> "VIEW_PATHS";
                    case NO_WEAK_SKILLS, NO_ELIGIBLE_SKILLS -> "EXPLORE_LEARNING";
                };
        return new LearningPathHomeSummaryResponse(
                now,
                state,
                counts,
                null,
                new Suggestion(source.get().attemptId(), result.state().name(), result.existingPathId(), action));
    }
}
