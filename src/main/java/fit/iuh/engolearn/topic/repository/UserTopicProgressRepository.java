package fit.iuh.engolearn.topic.repository;

import fit.iuh.engolearn.topic.model.UserTopicProgress;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface UserTopicProgressRepository extends MongoRepository<UserTopicProgress, String> {
    List<UserTopicProgress> findByUserId(String userId);

    List<UserTopicProgress> findByUserIdAndTopicIdIn(String userId, Collection<String> topicIds);

    Optional<UserTopicProgress> findByUserIdAndTopicId(String userId, String topicId);
}
