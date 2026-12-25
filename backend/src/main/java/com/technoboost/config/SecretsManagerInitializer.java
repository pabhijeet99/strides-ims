package com.technoboost.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads production configuration from one AWS Secrets Manager secret before the application context starts.
 *
 * <p>Runs only when the {@code prod} profile is active; dev and test never call AWS. The secret is a JSON object.
 * Database credentials are required and become {@code spring.datasource.*}, so Spring Boot builds the pool.
 * Every other key in {@link #OPTIONAL_KEYS} is copied as-is, which resolves the matching {@code ${...}}
 * placeholders in application.yml (for example {@code ${JWT_SECRET}}). A key that is missing or blank leaves the
 * yml value alone, so the secret never clobbers a default with an empty string.
 *
 * <p>Database keys may use either naming:
 * <ul>
 *   <li>{@code DATABASE_HOST, DATABASE_PORT, DATABASE_NAME, DATABASE_USER, DATABASE_PASSWORD}</li>
 *   <li>the RDS-managed format: {@code host, port, dbname, username, password}</li>
 * </ul>
 *
 * <p>Secret name and region: {@code aws.secretsmanager.secret-name} / {@code aws.secretsmanager.region}
 * (env {@code AWS_SECRET_NAME} / {@code AWS_REGION}). AWS credentials come from the SDK default chain
 * (instance/task role, env vars or profile). Registered in {@code META-INF/spring.factories}.
 */
@Slf4j
public class SecretsManagerInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    static final String PROPERTY_SOURCE_NAME = "awsSecretsManager";

    /** Keys copied from the secret when present and non-blank. Names match the env vars in application.yml. */
    static final List<String> OPTIONAL_KEYS = List.of(
            "JWT_SECRET",
            "CORS_ALLOWED_ORIGINS",
            "IMPORT_STORAGE_DIR",
            "AI_PROVIDER",
            "ANTHROPIC_API_KEY",
            "ANTHROPIC_MODEL",
            "OPENAI_API_KEY",
            "OPENAI_MODEL",
            "OPENAI_BASE_URL",
            "AZURE_OPENAI_API_KEY",
            "AZURE_OPENAI_ENDPOINT",
            "AZURE_OPENAI_DEPLOYMENT",
            "AZURE_OPENAI_API_VERSION");

    @Override
    public void initialize(ConfigurableApplicationContext ctx) {
        ConfigurableEnvironment env = ctx.getEnvironment();
        if (!env.acceptsProfiles(Profiles.of("prod"))) {
            return;
        }

        String secretName = env.getProperty("aws.secretsmanager.secret-name");
        String region = env.getProperty("aws.secretsmanager.region", "ap-south-1");
        if (secretName == null || secretName.isBlank()) {
            throw new IllegalStateException("aws.secretsmanager.secret-name (AWS_SECRET_NAME) must be set for the prod profile");
        }

        JsonNode json;
        try (SecretsManagerClient client = SecretsManagerClient.builder().region(Region.of(region)).build()) {
            String secretString = client.getSecretValue(GetSecretValueRequest.builder().secretId(secretName).build())
                    .secretString();
            json = new ObjectMapper().readTree(secretString);
        } catch (Exception e) {
            // Never include the secret value in the message.
            throw new IllegalStateException("Failed to load secret '" + secretName + "' from AWS Secrets Manager (" + region + ")", e);
        }

        Map<String, Object> props = buildProperties(json, secretName);
        env.getPropertySources().addFirst(new MapPropertySource(PROPERTY_SOURCE_NAME, props));
        log.info("Loaded prod configuration from AWS Secrets Manager secret '{}': {} (optional keys {})",
                secretName, props.get("spring.datasource.url"),
                OPTIONAL_KEYS.stream().filter(props::containsKey).toList());
    }

    /** Maps the secret JSON to Spring properties. Package-private for tests. */
    static Map<String, Object> buildProperties(JsonNode json, String secretName) {
        Map<String, Object> props = new LinkedHashMap<>();

        String host = required(json, secretName, "DATABASE_HOST", "host");
        String port = optional(json, "DATABASE_PORT", "port");
        String name = required(json, secretName, "DATABASE_NAME", "dbname");
        props.put("spring.datasource.url", "jdbc:postgresql://" + host + ":" + (port != null ? port : "5432") + "/" + name
                + "?reWriteBatchedInserts=true");
        props.put("spring.datasource.username", required(json, secretName, "DATABASE_USER", "username"));
        props.put("spring.datasource.password", required(json, secretName, "DATABASE_PASSWORD", "password"));

        for (String key : OPTIONAL_KEYS) {
            String value = optional(json, key);
            if (value != null) props.put(key, value);
        }
        return props;
    }

    /** The first present, non-blank value among {@code keys}, or {@code null}. */
    private static String optional(JsonNode json, String... keys) {
        for (String key : keys) {
            JsonNode node = json.get(key);
            if (node != null && node.isValueNode()) {
                String value = node.asString();
                if (value != null && !value.isBlank()) return value.trim();
            }
        }
        return null;
    }

    private static String required(JsonNode json, String secretName, String... keys) {
        String value = optional(json, keys);
        if (value == null) {
            throw new IllegalStateException("Secret '" + secretName + "' is missing " + String.join(" or ", keys));
        }
        return value;
    }
}
