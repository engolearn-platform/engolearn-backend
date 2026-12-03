package fit.iuh.engolearn.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("dev")
public class OpenApiConfig {
    private static final String BASE_PACKAGE = "fit.iuh.engolearn.";

    @Bean
    public OpenAPI engolearnOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("EngoLearn API")
                        .version("v1")
                        .description("REST API documentation. Sign in using POST /api/v1/auth/login; "
                                + "the browser automatically sends the HttpOnly ACCESS_TOKEN cookie "
                                + "on subsequent same-origin API requests. Existing role and ownership rules apply."))
                .components(new Components()
                        .addSecuritySchemes(
                                "accessCookie",
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.APIKEY)
                                        .in(SecurityScheme.In.COOKIE)
                                        .name("ACCESS_TOKEN")));
    }

    @Bean
    public GroupedOpenApi userApi() {
        return group("user", "user.controller");
    }

    @Bean
    public GroupedOpenApi topicApi() {
        return group("topic", "topic.controller");
    }

    @Bean
    public GroupedOpenApi learningPathApi() {
        return group("learning-path", "learningpath.controller");
    }

    @Bean
    public GroupedOpenApi assessmentApi() {
        return group("assessment", "assessment.controller");
    }

    @Bean
    public GroupedOpenApi placementApi() {
        return group("placement", "placement.controller");
    }

    @Bean
    public GroupedOpenApi grammarApi() {
        return group("grammar", "grammar.controller");
    }

    @Bean
    public GroupedOpenApi speakingApi() {
        return group("speaking", "speaking.controller");
    }

    @Bean
    public GroupedOpenApi subscriptionApi() {
        return group("subscription", "subscription.controller");
    }

    @Bean
    public GroupedOpenApi quotaApi() {
        return group("quota", "quota.controller");
    }

    @Bean
    public GroupedOpenApi paymentApi() {
        return group("payment", "payment.infra.web");
    }

    @Bean
    public GroupedOpenApi companionApi() {
        return group("ai-companion", "companion.controller");
    }

    @Bean
    public GroupedOpenApi microSkillApi() {
        return group("micro-skill", "microskill.controller");
    }

    @Bean
    public GroupedOpenApi managementDashboardApi() {
        return group("management-dashboard", "managementdashboard.controller");
    }

    private static GroupedOpenApi group(String name, String controllerPackage) {
        return GroupedOpenApi.builder()
                .group(name)
                .packagesToScan(BASE_PACKAGE + controllerPackage)
                .pathsToMatch("/api/**")
                .build();
    }
}
