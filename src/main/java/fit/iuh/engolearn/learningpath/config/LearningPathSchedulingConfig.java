package fit.iuh.engolearn.learningpath.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class LearningPathSchedulingConfig {

    @Bean
    Clock learningPathClock() {
        return Clock.systemUTC();
    }
}
