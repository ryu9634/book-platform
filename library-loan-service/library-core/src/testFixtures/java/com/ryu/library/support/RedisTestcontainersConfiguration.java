package com.ryu.library.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

// 세션을 Redis에 두는 앱(user, admin)의 통합 테스트용 Redis 컨테이너. core 모듈 테스트는 Redis를 쓰지 않아 따로 둡니다.
@TestConfiguration(proxyBeanMethods = false)
public class RedisTestcontainersConfiguration {

    public static final String IMAGE = "redis:7-alpine";

    // 이름을 "redis"로 주면 Spring Boot가 접속 정보(spring.data.redis.host, port)를 이 컨테이너로 덮어씁니다.
    @Bean
    @ServiceConnection(name = "redis")
    public GenericContainer<?> redisContainer() {
        return new GenericContainer<>(DockerImageName.parse(IMAGE)).withExposedPorts(6379);
    }
}
