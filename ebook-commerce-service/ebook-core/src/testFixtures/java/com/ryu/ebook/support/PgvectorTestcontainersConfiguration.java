package com.ryu.ebook.support;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * 의미 검색 통합 테스트용 PostgreSQL(pgvector 확장 포함) 컨테이너.
 * 이 설정을 가져오는 테스트는 @SpringBootTest(properties = "ebook.vector.enabled=true")로 의미 검색을 켜야 합니다.
 * (어떤 구현을 등록할지는 컨테이너가 뜨기 전에 정해지므로 여기서 켤 수 없습니다.)
 */
@TestConfiguration(proxyBeanMethods = false)
public class PgvectorTestcontainersConfiguration {

    public static final String IMAGE = "pgvector/pgvector:0.8.2-pg17";
    private static final int PORT = 5432;
    private static final String DATABASE = "ebook_vector";
    private static final String USERNAME = "ebook";
    private static final String PASSWORD = "test-only";

    @Bean
    public GenericContainer<?> pgvectorContainer() {
        return new GenericContainer<>(DockerImageName.parse(IMAGE))
                .withEnv("POSTGRES_DB", DATABASE)
                .withEnv("POSTGRES_USER", USERNAME)
                .withEnv("POSTGRES_PASSWORD", PASSWORD)
                .withExposedPorts(PORT)
                // PostgreSQL은 초기화하면서 한 번 내렸다가 다시 뜹니다. 두 번째 "ready" 로그가 진짜 준비 완료입니다.
                .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2)
                        .withStartupTimeout(Duration.ofMinutes(2)));
    }

    @Bean
    public DynamicPropertyRegistrar pgvectorProperties(@Qualifier("pgvectorContainer") GenericContainer<?> pgvectorContainer) {
        return registry -> {
            registry.add("ebook.vector.url", () -> "jdbc:postgresql://" + pgvectorContainer.getHost() + ":"
                    + pgvectorContainer.getMappedPort(PORT) + "/" + DATABASE);
            registry.add("ebook.vector.username", () -> USERNAME);
            registry.add("ebook.vector.password", () -> PASSWORD);
        };
    }
}
