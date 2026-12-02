package fit.iuh.engolearn.assessment.repository;

import fit.iuh.engolearn.assessment.model.AssessmentAttempt;
import fit.iuh.engolearn.assessment.model.enums.AssessmentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class AssessmentHomeSummaryRepository {
    private final MongoTemplate mongo;

    public AssessmentAttempt latestReady(String owner, boolean includeDemonstration) {
        var criteria = Criteria.where("user_id")
                .is(owner)
                .and("status")
                .is(AssessmentStatus.READY)
                .and("submitted_at")
                .ne(null);
        if (!includeDemonstration)
            criteria = criteria.and("paper.demonstration").ne(true);
        var query = Query.query(criteria)
                .with(Sort.by(Sort.Direction.DESC, "submitted_at", "_id"))
                .limit(1);
        query.fields()
                .include(
                        "user_id",
                        "status",
                        "submitted_at",
                        "level",
                        "correct_count",
                        "reading_correct",
                        "listening_correct",
                        "skill_results",
                        "analysis_grants",
                        "paper");
        return mongo.findOne(query, AssessmentAttempt.class);
    }
}
