package com.garagepro.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

/**
 * Spring AI refuses to start when the OpenAI key is blank. This keeps the application bootable without an AI key:
 * a blank key is replaced by a harmless placeholder and AiService reports "not configured" to the user.
 */
public class ApiKeyGuardPostProcessor implements EnvironmentPostProcessor, Ordered {
    public static final String PLACEHOLDER = "not-configured";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String key = environment.getProperty("spring.ai.openai.api-key");
        if (key == null || key.isBlank()) {
            environment.getPropertySources().addFirst(
                    new MapPropertySource("garageproAiKeyGuard", Map.of("spring.ai.openai.api-key", PLACEHOLDER)));
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
