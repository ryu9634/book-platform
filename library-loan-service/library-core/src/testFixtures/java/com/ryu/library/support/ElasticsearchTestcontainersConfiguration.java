package com.ryu.library.support;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;

/**
 * 검색 엔진 통합 테스트용 Elasticsearch 컨테이너.
 * 운영과 같은 이미지를 쓰려고 docker/elasticsearch/Dockerfile(Nori 플러그인 포함)을 그대로 빌드합니다.
 * 이 설정을 가져오는 테스트는 @SpringBootTest(properties = "library.search.enabled=true")로 검색 엔진을 켜야 합니다.
 * (어떤 구현을 등록할지는 컨테이너가 뜨기 전에 정해지므로 여기서 켤 수 없습니다.)
 */
@TestConfiguration(proxyBeanMethods = false)
public class ElasticsearchTestcontainersConfiguration {

    // 테스트는 모듈 폴더(library-core 등)에서 실행되므로 저장소 루트는 두 단계 위입니다.
    private static final Path DOCKERFILE = Path.of("../../docker/elasticsearch/Dockerfile");
    private static final int PORT = 9200;

    @Bean
    public GenericContainer<?> elasticsearchContainer() {
        return new GenericContainer<>(new ImageFromDockerfile("book-platform/elasticsearch-test", false)
                .withDockerfile(DOCKERFILE))
                // 노드 하나로 띄우고, 테스트라 보안(TLS, 비밀번호)은 끕니다. 힙은 CI 러너 메모리에 맞춰 작게 잡습니다.
                .withEnv("discovery.type", "single-node")
                .withEnv("xpack.security.enabled", "false")
                .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
                .withExposedPorts(PORT)
                .waitingFor(Wait.forHttp("/_cluster/health").forStatusCode(200)
                        .withStartupTimeout(Duration.ofMinutes(3)));
    }

    @Bean
    public DynamicPropertyRegistrar elasticsearchProperties(
            @Qualifier("elasticsearchContainer") GenericContainer<?> elasticsearchContainer) {
        return registry -> registry.add("spring.elasticsearch.uris",
                () -> "http://" + elasticsearchContainer.getHost() + ":" + elasticsearchContainer.getMappedPort(PORT));
    }
}
