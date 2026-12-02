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
public class AssessmentSkillVo implements fit.iuh.engolearn.shared.EmbeddedDocument {
    @Field("code")
    private String code;

    @Field("name")
    private String name;

    @Field("example")
    private String example;

    @Field("section")
    private AssessmentSection section;
}
