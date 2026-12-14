package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.parchiflow.config.AppProperties;
import com.parchiflow.config.StartupConfigValidator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;

/** Proves fail-fast: the context refuses to start with a missing / short / placeholder JWT secret or wildcard origin (non-test profile). */
class StartupConfigValidatorTest {

    @EnableConfigurationProperties(AppProperties.class)
    @Import(StartupConfigValidator.class)
    static class Cfg {}

    private static final String GOOD = "Zk3vQ9xLw2Pq7TnB5yR8uHc1Ad4Ge6Jm0Sf";

    private ApplicationContextRunner runner(String secret, String origin) {
        return new ApplicationContextRunner()
                .withUserConfiguration(Cfg.class)
                .withPropertyValues("app.jwt.secret=" + secret, "app.jwt.access-ttl-minutes=15",
                        "app.cors.allowed-origin=" + origin, "app.ai.enabled=false", "app.swagger.enabled=false");
    }

    @Test
    void blankSecretFailsStartup() {
        runner("", "http://localhost:5173").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(ctx.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class)
                    .rootCause().hasMessageContaining("JWT_SECRET is not set");
        });
    }

    @Test
    void shortSecretFailsStartup() {
        runner("short-secret-123", "http://localhost:5173").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("at least 32");
        });
    }

    @Test
    void placeholderSecretFailsStartup() {
        runner("changeme-changeme-changeme-changeme-1234", "http://localhost:5173")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void wildcardOriginFailsStartup() {
        runner(GOOD, "*").run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void sloppyOriginsFailStartup() {
        for (String origin : new String[] {"localhost:5173", "ftp://x.com", "http://x.com/path", "http://*.x.com"}) {
            runner(GOOD, origin).run(ctx -> assertThat(ctx).hasFailed());
        }
    }

    @Test
    void originIsTrimmedAndAccepted() {
        runner(GOOD, "  http://localhost:5173  ").run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void swaggerRequiresLocalOrDevProfile() {
        runner(GOOD, "http://localhost:5173").withPropertyValues("app.swagger.enabled=true")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("SWAGGER_ENABLED");
                });
        runner(GOOD, "http://localhost:5173").withPropertyValues("app.swagger.enabled=true", "spring.profiles.active=prod")
                .run(ctx -> assertThat(ctx).hasFailed());
        runner(GOOD, "http://localhost:5173").withPropertyValues("app.swagger.enabled=true", "spring.profiles.active=local")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void goodConfigStarts() {
        runner(GOOD, "http://localhost:5173").run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void prodRequiresPostgresUrl() {
        runner(GOOD, "https://parchiflow.vercel.app").withPropertyValues("spring.profiles.active=prod")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("DB_URL");
                });
        runner(GOOD, "https://parchiflow.vercel.app").withPropertyValues("spring.profiles.active=prod",
                        "spring.datasource.url=jdbc:h2:mem:prod")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("jdbc:postgresql:");
                });
        runner(GOOD, "https://parchiflow.vercel.app").withPropertyValues("spring.profiles.active=prod",
                        "spring.datasource.url=jdbc:postgresql://localhost:5432/parchiflow")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("sslmode=verify-full");
                });
        runner(GOOD, "https://parchiflow.vercel.app").withPropertyValues("spring.profiles.active=prod",
                        "spring.datasource.url=jdbc:postgresql://localhost:5432/parchiflow?sslmode=verify-full")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void prodRejectsPoolerHostAndWeakSsl() {
        String origin = "https://parchiflow.vercel.app";
        runner(GOOD, origin).withPropertyValues("spring.profiles.active=prod",
                        "spring.datasource.url=jdbc:postgresql://ep-x-pooler.ap-southeast-1.aws.neon.tech/neondb?sslmode=verify-full")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("-pooler");
                });
        runner(GOOD, origin).withPropertyValues("spring.profiles.active=prod",
                        "spring.datasource.url=jdbc:postgresql://ep-x.ap-southeast-1.aws.neon.tech/neondb?sslmode=require")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("sslmode=verify-full");
                });
        runner(GOOD, origin).withPropertyValues("spring.profiles.active=prod",
                        "spring.datasource.url=jdbc:postgresql://ep-x.ap-southeast-1.aws.neon.tech/neondb?sslmode=verify-full&ApplicationName=parchi_api")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }
}
