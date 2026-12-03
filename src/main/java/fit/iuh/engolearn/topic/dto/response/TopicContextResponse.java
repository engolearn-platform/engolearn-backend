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
public class TopicContextResponse {
    private String scenarioDescription;
    private String promptingQuestion;
    private List<TopicDialogueTurnResponse> dialogue;
    private Integer durationSec;
    private String tips;
    private String imageUrl;
    private String dialogueAudioUrl;
}
