package fit.iuh.engolearn.topic.repository;

import fit.iuh.engolearn.topic.model.TopicRetryRuntime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface TopicRetryRuntimeRepository extends MongoRepository<TopicRetryRuntime, String> {
    List<TopicRetryRuntime> findByUserId(String userId);

    List<TopicRetryRuntime> findByUserIdAndTopicIdIn(String userId, Collection<String> topicIds);
}
