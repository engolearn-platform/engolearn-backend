package fit.iuh.engolearn.assessment.config;

import fit.iuh.engolearn.assessment.model.*;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.MongoPersistentEntityIndexResolver;

@Configuration
public class AssessmentIndexConfig {
    @Bean
    ApplicationRunner assessmentIndexes(MongoTemplate mongo, ObjectProvider<MongoTransactionManager> transactions) {
        return args -> {
            if (transactions.getIfAvailable() == null) return;
            var resolver =
                    new MongoPersistentEntityIndexResolver(mongo.getConverter().getMappingContext());
            for (var type : List.of(
                    AssessmentPaper.class,
                    AssessmentAttempt.class,
                    AssessmentGate.class,
                    AssessmentGrantRevocationDocument.class,
                    AssessmentDraft.class,
                    AssessmentAudioAsset.class)) {
                if (!mongo.collectionExists(type)) mongo.createCollection(type);
                resolver.resolveIndexFor(type)
                        .forEach(index -> mongo.indexOps(type).ensureIndex(index));
            }
        };
    }
}
