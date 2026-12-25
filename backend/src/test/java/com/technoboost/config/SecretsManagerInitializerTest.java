package com.technoboost.config;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecretsManagerInitializerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private Map<String, Object> props(String json) {
        return SecretsManagerInitializer.buildProperties(mapper.readTree(json), "test/secret");
    }

    @Test
    void mapsDatabaseKeysAndOptionalKeys() {
        Map<String, Object> p = props("""
                {"DATABASE_HOST":"db.example","DATABASE_PORT":"6543","DATABASE_NAME":"strides",
                 "DATABASE_USER":"app","DATABASE_PASSWORD":"pw",
                 "JWT_SECRET":"abc","ANTHROPIC_API_KEY":"  ","UNLISTED_KEY":"x"}""");

        assertThat(p).containsEntry("spring.datasource.url", "jdbc:postgresql://db.example:6543/strides?reWriteBatchedInserts=true")
                .containsEntry("spring.datasource.username", "app")
                .containsEntry("spring.datasource.password", "pw")
                .containsEntry("JWT_SECRET", "abc")
                .doesNotContainKey("ANTHROPIC_API_KEY")   // blank must not clobber the yml default
                .doesNotContainKey("UNLISTED_KEY");       // only known keys are copied
    }

    @Test
    void acceptsRdsManagedFormatWithNumericPort() {
        Map<String, Object> p = props("""
                {"host":"rds.example","port":5432,"dbname":"strides","username":"admin","password":"pw","engine":"postgres"}""");

        assertThat(p).containsEntry("spring.datasource.url", "jdbc:postgresql://rds.example:5432/strides?reWriteBatchedInserts=true")
                .containsEntry("spring.datasource.username", "admin");
    }

    @Test
    void failsWithoutRevealingValuesWhenDatabaseKeyMissing() {
        assertThatThrownBy(() -> props("""
                {"DATABASE_HOST":"db.example","DATABASE_NAME":"strides","DATABASE_USER":"app"}"""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Secret 'test/secret' is missing DATABASE_PASSWORD or password");
    }

    @Test
    void doesNothingOutsideProd() {
        try (GenericApplicationContext ctx = new GenericApplicationContext()) {
            ctx.getEnvironment().setActiveProfiles("test");
            new SecretsManagerInitializer().initialize(ctx);
            assertThat(ctx.getEnvironment().getPropertySources().contains(SecretsManagerInitializer.PROPERTY_SOURCE_NAME)).isFalse();
        }
    }
}
