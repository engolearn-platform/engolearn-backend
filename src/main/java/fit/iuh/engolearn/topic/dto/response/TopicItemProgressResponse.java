package fit.iuh.engolearn.topic.dto.response;

import fit.iuh.engolearn.topic.model.enums.ItemProgressStatus;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TopicItemProgressResponse {
    private String topicItemId;
    private ItemProgressStatus status;
    private Integer firstTryCorrectCount;
    private Integer totalQuizCount;
    private Instant completedAt;
}
