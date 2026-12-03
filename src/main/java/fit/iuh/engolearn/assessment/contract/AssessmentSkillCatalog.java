package fit.iuh.engolearn.assessment.contract;

import java.util.Arrays;
import java.util.Optional;

/** Skill codes with an agreed Assessment to Learning Path mapping. */
public enum AssessmentSkillCatalog {
    R01("MS-R-SPECIFIC", "READING", "Reading for Specific Information"),
    R02("MS-R-GIST", "READING", "Reading for Gist"),
    R04("MS-R-INFERENCE", "READING", "Inference & Author's View"),
    L01("MS-L-GIST", "LISTENING", "Listening for Gist"),
    L03("MS-L-SPECIFIC", "LISTENING", "Listening for Specific Information");

    private final String code;
    private final String section;
    private final String learningPathName;

    AssessmentSkillCatalog(String code, String section, String learningPathName) {
        this.code = code;
        this.section = section;
        this.learningPathName = learningPathName;
    }

    public String code() {
        return code;
    }

    public String section() {
        return section;
    }

    public String learningPathName() {
        return learningPathName;
    }

    public static Optional<AssessmentSkillCatalog> find(String code) {
        return Arrays.stream(values())
                .filter(skill -> skill.name().equals(code) || skill.code.equals(code))
                .findFirst();
    }

    public static String canonicalCode(String code) {
        return find(code).map(AssessmentSkillCatalog::code).orElse(code);
    }
}
