package fit.iuh.engolearn.assessment.model.vo;

import fit.iuh.engolearn.assessment.model.enums.*;
import java.util.*;
import lombok.*;
import org.springframework.data.mongodb.core.index.*;
import org.springframework.data.mongodb.core.mapping.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode
public class AssessmentUnitVo implements fit.iuh.engolearn.shared.EmbeddedDocument {
    @Field("kind")
    private AssessmentUnitKind kind;

    @Field("passage")
    private String passage;

    @Field("audio_path")
    private String audioPath;

    @Field("audio_sha256")
    private String audioSha256;

    @Field("questions")
    private List<AssessmentQuestionVo> questions;

    @Field("audio_media_id")
    private String audioMediaId;

    public AssessmentUnitVo(
            AssessmentUnitKind kind,
            String passage,
            String audioPath,
            String audioSha256,
            List<AssessmentQuestionVo> questions) {
        this(kind, passage, audioPath, audioSha256, questions, null);
    }

    public boolean hasAudio() {
        return audioMediaId != null || audioPath != null;
    }
}
