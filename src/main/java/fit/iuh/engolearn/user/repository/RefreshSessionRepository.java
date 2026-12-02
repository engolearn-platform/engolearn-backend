package fit.iuh.engolearn.user.repository;

import fit.iuh.engolearn.user.model.RefreshSession;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface RefreshSessionRepository
        extends MongoRepository<RefreshSession, String>, RefreshSessionRepositoryCustom {
    Optional<RefreshSession> findBySessionId(String sessionId);
}
