package fit.iuh.engolearn.speaking.repository;

import fit.iuh.engolearn.speaking.model.SpeakingTurn;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface SpeakingTurnRepository extends MongoRepository<SpeakingTurn, String> {
    List<SpeakingTurn> findBySessionIdOrderByValueSequenceAsc(String sessionId);

    List<SpeakingTurn> findBySessionIdAndValueSealedAtIsNotNullOrderByValueSequenceAsc(String sessionId);

    Optional<SpeakingTurn> findByIdAndSessionId(String id, String sessionId);

    Optional<SpeakingTurn> findBySessionIdAndValueClientTurnId(String sessionId, String clientTurnId);
}
