package com.ryu.ebook.admin.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

// 이벤트 흐름 통합 테스트용 Kafka 컨테이너(KRaft 모드라 ZooKeeper가 없습니다). 접속 주소는 Spring Boot가 이 컨테이너로 덮어씁니다.
@TestConfiguration(proxyBeanMethods = false)
public class KafkaTestcontainersConfiguration {

    public static final String IMAGE = "apache/kafka:4.2.1";

    @Bean
    @ServiceConnection
    public KafkaContainer kafkaContainer() {
        return new KafkaContainer(DockerImageName.parse(IMAGE));
    }
}
