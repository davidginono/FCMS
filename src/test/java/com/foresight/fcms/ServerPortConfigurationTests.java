package com.foresight.fcms;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;

class ServerPortConfigurationTests {
    @Test
    void defaultsTo8081AndAcceptsADeploymentOverride() throws IOException {
        var environment = new MockEnvironment();
        var configuration = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        configuration.forEach(environment.getPropertySources()::addLast);

        assertEquals("8081", environment.getRequiredProperty("server.port"));
        environment.setProperty("PORT", "9191");
        assertEquals("9191", environment.getRequiredProperty("server.port"));
    }
}
