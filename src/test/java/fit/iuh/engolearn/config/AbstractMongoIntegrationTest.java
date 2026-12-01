package fit.iuh.engolearn.config;

import com.github.dockerjava.api.model.Ulimit;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Singleton container per JVM: started once, never stopped (Ryuk cleans up at exit).
 * Subclasses must declare {@code @EnabledIfDockerAvailable} (not inherited) so the context
 * never starts — and {@code getReplicaSetUrl(...)} is never called — when Docker is absent.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
public abstract class AbstractMongoIntegrationTest {

    // Replica-set mode is not automatic in Testcontainers 2.x; withReplicaSet() is the
    // prerequisite for real @Transactional behaviour.
    private static final MongoDBContainer MONGO = new MongoDBContainer(
            DockerImageName.parse("mongo:8.0.29-noble"))
            .withReplicaSet()
            .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig()
                    .withUlimits(new Ulimit[]{new Ulimit("nofile", 64000L, 64000L)}));

    static {
        if (DockerClientFactory.instance().isDockerAvailable()) {
            MONGO.start();
        }
    }

    private static final String TEST_DB_NAME = "engolearn_it";

    // Suppliers stay lazy so nothing runs when Docker skips; spring.mongodb.database must be
    // registered because application.yaml's value wins over the URI's database path.
    @DynamicPropertySource
    static void mongodbProperties(DynamicPropertyRegistry registry) {
        registerIsolatedMongo(registry, TEST_DB_NAME);
    }

    // Context smoke tests can use the same disposable server with a separate database.
    public static void registerIsolatedMongo(DynamicPropertyRegistry registry, String database) {
        registry.add("spring.mongodb.uri", () -> MONGO.getReplicaSetUrl(database));
        registry.add("spring.mongodb.database", () -> database);
        registry.add("engolearn.mongodb.transactions.enabled", () -> "true");
    }

    @Autowired
    protected MongoTemplate mongoTemplate;

    // Plain spring-web client, not Boot's TestRestTemplate: that lives in
    // spring-boot-resttestclient (needs spring-boot-restclient), which we do not depend on.
    protected RestTemplate restTemplate = new RestTemplate();

    @LocalServerPort
    protected int port;

    // The static container is shared by every subclass; dropping the dedicated IT
    // database before each test prevents fixture leakage across classes.
    @BeforeEach
    void dropTestDatabase() {
        mongoTemplate.getDb().drop();
    }
}
