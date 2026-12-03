package fit.iuh.engolearn.learningpath.repository;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

@Repository
public class QuestionPoolRepository {

    private final MongoTemplate mongoTemplate;

    public long countAll() {
        return mongoTemplate.count(new Query(), "question_pool");
    }

    public QuestionPoolRepository(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    public boolean hasPassageReferences(String passageId) {
        return mongoTemplate.exists(Query.query(Criteria.where("passage_id").is(passageId)), "question_pool");
    }

    public long countPassageReferences(String passageId) {
        return mongoTemplate.count(Query.query(Criteria.where("passage_id").is(passageId)), "question_pool");
    }

    public long countActivePassageReferences(String passageId) {
        return mongoTemplate.count(
                Query.query(
                        Criteria.where("passage_id").is(passageId).and("status").is("ACTIVE")),
                "question_pool");
    }

    public Map<String, Long> countReferencesByPassageIds(Set<String> passageIds) {
        if (passageIds.isEmpty()) return Map.of();
        return mongoTemplate
                .aggregate(
                        Aggregation.newAggregation(
                                Aggregation.match(Criteria.where("passage_id").in(passageIds)),
                                Aggregation.group("passage_id").count().as("count")),
                        "question_pool",
                        Document.class)
                .getMappedResults()
                .stream()
                .filter(row -> row.get("_id") instanceof String id && passageIds.contains(id))
                .collect(Collectors.toUnmodifiableMap(
                        row -> row.getString("_id"), row -> ((Number) row.get("count")).longValue()));
    }

    public long countIncompatiblePassageReferences(String passageId, String skill, String level) {
        Criteria malformedArrays = new Criteria()
                .andOperator(
                        Criteria.where("passage_id").is(passageId),
                        new Criteria()
                                .orOperator(
                                        Criteria.where("skill").type(4),
                                        Criteria.where("level").type(4)));
        // Mongo scalar equality also matches array elements; classifications must be scalar strings.
        Criteria mismatch =
                new Criteria().orOperator(incompatiblePassageCriteria(passageId, skill, level), malformedArrays);
        return mongoTemplate.count(Query.query(mismatch), "question_pool");
    }

    public boolean hasIncompatiblePassageReferences(String passageId, String skill, String level) {
        return mongoTemplate.exists(Query.query(incompatiblePassageCriteria(passageId, skill, level)), "question_pool");
    }

    private Criteria incompatiblePassageCriteria(String passageId, String skill, String level) {
        return new Criteria()
                .andOperator(
                        Criteria.where("passage_id").is(passageId),
                        new Criteria()
                                .orOperator(
                                        Criteria.where("skill").ne(skill),
                                        Criteria.where("level").ne(level)));
    }

    public long countActive(String microSkill, String level) {
        return mongoTemplate.count(Query.query(activeCriteria(microSkill, level)), "question_pool");
    }

    public List<Document> sampleActive(String microSkill, String level, int count) {
        return mongoTemplate
                .aggregate(
                        Aggregation.newAggregation(
                                Aggregation.match(activeCriteria(microSkill, level)), Aggregation.sample(count)),
                        "question_pool",
                        Document.class)
                .getMappedResults();
    }

    public Map<String, Document> findPassages(Set<String> passageIds) {
        if (passageIds.isEmpty()) {
            return Map.of();
        }
        Query query = Query.query(Criteria.where("passage_id").in(passageIds));
        return mongoTemplate.find(query, Document.class, "question_pool_passages").stream()
                .collect(Collectors.toMap(d -> d.getString("passage_id"), Function.identity()));
    }

    public void insertSnapshots(
            ObjectId pathId, String userId, List<Document> questions, Map<String, Document> passages, Date createdAt) {
        List<Document> snapshots = questions.stream()
                .map(question -> snapshot(pathId, userId, question, passages, createdAt))
                .toList();
        mongoTemplate.insert(snapshots, "learning_path_questions");
    }

    private Criteria activeCriteria(String microSkill, String level) {
        return Criteria.where("micro_skill")
                .is(microSkill)
                .and("level")
                .is(level)
                .and("status")
                .is("ACTIVE");
    }

    private Document snapshot(
            ObjectId pathId, String userId, Document question, Map<String, Document> passages, Date createdAt) {
        String passageId = question.getString("passage_id");
        Document passage = passageId == null ? null : passages.get(passageId);
        if ("LISTENING".equals(question.getString("skill")) && passageId == null) {
            throw new IllegalStateException("Listening question is missing its passage");
        }
        if (passageId != null
                && (passage == null
                        || !"ACTIVE".equals(passage.getString("status"))
                        || !question.getString("skill").equals(passage.getString("skill"))
                        || !question.getString("level").equals(passage.getString("level")))) {
            throw new IllegalStateException("Question Pool passage is unavailable or mismatched");
        }
        Object mediaId = passage == null ? null : passage.get("audio_media_id");
        if (mediaId != null && (!(mediaId instanceof String value) || value.isBlank())) {
            throw new IllegalStateException("Passage audio media reference is invalid");
        }
        if ("LISTENING".equals(question.getString("skill"))) {
            Document audio = mediaId == null ? passage.get("audio", Document.class) : null;
            if ((mediaId == null && (audio == null || audio.getString("url") == null))
                    || passage.getString("transcript") == null) {
                throw new IllegalStateException("Listening passage is missing audio or transcript");
            }
        }
        Document passageSnapshot = passage == null
                ? null
                : new Document("passage_id", passageId)
                        .append("title", passage.getString("title"))
                        .append("text", passage.getString("text"))
                        .append("audio_media_id", mediaId)
                        .append("audio", mediaId == null ? passage.get("audio") : null)
                        .append("transcript", passage.getString("transcript"))
                        .append("revision", passage.get("revision"));
        return new Document("path_id", pathId)
                .append("user_id", userId)
                .append("question_id", question.getString("question_id"))
                .append("skill", question.getString("skill"))
                .append("micro_skill", question.getString("micro_skill"))
                .append("level", question.getString("level"))
                .append("passage", passageSnapshot)
                .append("prompt", question.getString("prompt"))
                .append("options", question.get("options"))
                .append("correct_option_id", question.getString("correct_option_id"))
                .append("explanation", question.getString("explanation"))
                .append("pool_revision", question.get("revision"))
                .append("created_at", createdAt);
    }
}
