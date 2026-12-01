package fit.iuh.engolearn.speaking.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@ConfigurationProperties(prefix = "engolearn.speaking")
public class SpeakingProviderProperties {
    private final AssemblyAi assemblyai = new AssemblyAi();
    private final Gemini gemini = new Gemini();
    private final Cartesia cartesia = new Cartesia();
    private final Realtime realtime = new Realtime();
    private final Azure azure = new Azure();
    private final Assessment assessment = new Assessment();

    @Getter
    @Setter
    public static class Azure {
        private boolean enabled = true;
        private String apiKey;
        private String region;
    }

    @Getter
    @Setter
    public static class Assessment {
        private int audioWorkers = 1;
        private int audioQueueCapacity = 50;
        private Duration audioTimeout = Duration.ofSeconds(20);
        private int audioTransientRetries = 1;
        private Duration audioDeadline = Duration.ofSeconds(30);
        private boolean languageEnabled = true;
        private Duration languageTimeout = Duration.ofSeconds(30);
    }

    @Getter
    @Setter
    public static class Realtime {
        private int workers = 4;
        private int queueCapacity = 24;
        private int maxConnections = 128;
        private int maxFramesPerSecond = 160;
        private int maxCommandsPerSecond = 16;
    }

    @Getter
    @Setter
    public static class AssemblyAi {
        private String apiKey;
        private String endpoint;
        private String model;
        private Duration connectTimeout;
        private Duration finalizationTimeout;
    }

    @Getter
    @Setter
    public static class Gemini {
        private String apiKey;
        private String endpoint;
        private String model;
        private Duration conversationTimeout;
        private Duration openingTimeout;
    }

    @Getter
    @Setter
    public static class Cartesia {
        private String apiKey;
        private String voice;
        private String model;
        private String endpoint;
        private String apiVersion;
        private Duration timeout;
    }
}
