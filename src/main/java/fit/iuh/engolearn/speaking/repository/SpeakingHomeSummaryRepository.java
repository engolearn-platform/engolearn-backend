package fit.iuh.engolearn.speaking.repository;

import fit.iuh.engolearn.speaking.model.SpeakingSession;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class SpeakingHomeSummaryRepository {
    private final MongoTemplate mongo;

    public Summary read(String owner) {
        var projection = new Document();
        for (String field : List.of(
                "snapshot.title",
                "created_at",
                "ended_at",
                "status",
                "speech_duration_ms",
                "assessment_status",
                "assessment.pronunciation.status",
                "assessment.pronunciation.score",
                "assessment.pronunciation.reason",
                "assessment.fluency.status",
                "assessment.fluency.score",
                "assessment.fluency.reason",
                "assessment.grammar.status",
                "assessment.grammar.score",
                "assessment.grammar.reason",
                "assessment.vocabulary.status",
                "assessment.vocabulary.score",
                "assessment.vocabulary.reason")) projection.append(field, 1);
        List<AggregationOperation> stages = List.of(
                context -> new Document("$match", new Document("owner_id", owner).append("deleted_at", null)),
                context -> new Document(
                        "$facet",
                        new Document(
                                        "totals",
                                        List.of(new Document(
                                                "$group",
                                                new Document("_id", null)
                                                        .append("count", new Document("$sum", 1))
                                                        .append(
                                                                "speech",
                                                                new Document("$sum", "$speech_duration_ms")))))
                                .append(
                                        "latest",
                                        List.of(
                                                new Document("$sort", new Document("created_at", -1).append("_id", -1)),
                                                new Document("$limit", 1),
                                                new Document("$project", projection)))));
        var result = mongo.aggregate(Aggregation.newAggregation(stages), "speaking_v2_sessions", Document.class)
                .getUniqueMappedResult();
        if (result == null) throw new IllegalStateException("Missing Speaking summary aggregation result");
        var totals = result.getList("totals", Document.class);
        var latest = result.getList("latest", Document.class);
        if (totals.isEmpty() && latest.isEmpty()) return new Summary(0, 0, null);
        if (totals.size() != 1 || latest.size() != 1) throw new IllegalStateException("Inconsistent Speaking summary");
        return new Summary(
                ((Number) totals.getFirst().get("count")).longValue(),
                ((Number) totals.getFirst().get("speech")).longValue(),
                mongo.getConverter().read(SpeakingSession.class, latest.getFirst()));
    }

    public record Summary(long sessionCount, long speechDurationMs, SpeakingSession latestSession) {}
}
