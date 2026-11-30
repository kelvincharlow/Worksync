package com.eclectics.worksync.deployment;

import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;
import static org.assertj.core.api.Assertions.assertThat;

/** Exercises the real shared property without starting DB, Auth or SMTP. */
class RenderPortConfigurationTests {
    private String port(Map<String,Object> settings) throws Exception {
        var properties = new Properties();
        try (var input = getClass().getResourceAsStream("/application.properties")) {
            properties.load(input);
        }
        var environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("operator",settings));
        environment.getPropertySources().addLast(new PropertiesPropertySource("application",properties));
        return environment.getProperty("server.port");
    }
    @Test void defaultLocalPort() throws Exception { assertThat(port(Map.of())).isEqualTo("8080"); }
    @Test void localOverridePreserved() throws Exception { assertThat(port(Map.of("SERVER_PORT","8085"))).isEqualTo("8085"); }
    @Test void renderPortSupported() throws Exception { assertThat(port(Map.of("PORT","10000"))).isEqualTo("10000"); }
    @Test void explicitSpringServerOverrideTakesPriority() throws Exception { assertThat(port(Map.of("PORT","10001","SERVER_PORT","8085"))).isEqualTo("8085"); }
}
