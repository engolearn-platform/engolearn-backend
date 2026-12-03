package fit.iuh.engolearn.assessment.repository;

import static org.assertj.core.api.Assertions.*;

import fit.iuh.engolearn.config.AbstractMongoIntegrationTest;
import java.time.Instant;
import java.util.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

@EnabledIfDockerAvailable
class AssessmentHomeSummaryRepositoryIntegrationTest extends AbstractMongoIntegrationTest {
    @Autowired
    AssessmentHomeSummaryRepository reads;

    @AfterEach
    void clearDisposableDatabase() {
        mongoTemplate.getDb().drop();
    }

    @Test
    void latestIsOwnerScopedReadyAndDemoAwareWithoutWrites() {
        var at = Instant.parse("2026-11-28T00:00:00Z");
        var collection = mongoTemplate.getCollection("assessment_attempts");
        var ownId = new ObjectId();
        collection.insertMany(List.of(
                row(ownId, "owner", "READY", at, false),
                row(new ObjectId(), "other", "READY", at.plusSeconds(5), false),
                row(new ObjectId(), "owner", "NO_RESULT", at.plusSeconds(6), false),
                row(new ObjectId(), "owner", "READY", at.plusSeconds(7), true)));
        var before = collection.find().sort(new Document("_id", 1)).into(new ArrayList<>());
        assertThat(reads.latestReady("owner", false).getId()).isEqualTo(ownId.toHexString());
        assertThat(reads.latestReady("owner", true).getPaper().isDemonstration())
                .isTrue();
        assertThat(reads.latestReady("empty", false)).isNull();
        assertThat(collection.find().sort(new Document("_id", 1)).into(new ArrayList<>()))
                .isEqualTo(before);
    }

    private Document row(ObjectId id, String owner, String status, Instant at, boolean demo) {
        return new Document("_id", id)
                .append("user_id", owner)
                .append("request_id", id.toHexString())
                .append("status", status)
                .append("submitted_at", Date.from(at))
                .append("paper", new Document("demonstration", demo));
    }
}
