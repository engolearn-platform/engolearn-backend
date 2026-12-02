package fit.iuh.engolearn.topic.dto.response;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TopicExpressionBlockResponse {
    private List<TopicExpressionPurposeResponse> purposes;
    private String tips;
    private String groupId;
}
