package com.ryu.ebook.ebook.vector;

import com.zaxxer.hikari.HikariDataSource;
import java.util.function.Supplier;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

// ebook.vector.enabled 값에 따라 실제 벡터 저장소 구현과 "꺼짐" 구현 중 하나를 등록합니다.
@Configuration
@EnableConfigurationProperties(EbookVectorProperties.class)
public class EbookVectorConfig {

    @Bean
    @ConditionalOnProperty(prefix = "ebook.vector", name = "enabled", havingValue = "true")
    public EbookVectorClient pgVectorEbookVectorClient(EbookVectorProperties properties,
            ObjectProvider<EmbeddingModel> embeddingModel, VectorDataSource vectorDataSource) {
        Supplier<VectorStore> factory = () -> connect(properties, embeddingModel.getObject(), vectorDataSource);
        return new PgVectorEbookVectorClient(factory, properties.similarityThreshold());
    }

    /**
     * PostgreSQL 연결 풀. DataSource 타입의 빈으로 등록하지 않고 감싸서 둡니다.
     * DataSource 빈이 하나 더 생기면 Spring Boot가 Oracle용 DataSource를 자동으로 만들지 않고,
     * JPA와 Flyway가 어느 쪽을 써야 할지 모호해지기 때문입니다.
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "ebook.vector", name = "enabled", havingValue = "true")
    public VectorDataSource vectorDataSource(EbookVectorProperties properties) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setPoolName("vector-pool");
        dataSource.setJdbcUrl(properties.url());
        dataSource.setUsername(properties.username());
        dataSource.setPassword(properties.password());
        dataSource.setMaximumPoolSize(5);
        // 연결하지 못해도 풀 생성은 실패하지 않게 합니다. 실제 연결은 처음 쓸 때 시도합니다.
        dataSource.setInitializationFailTimeout(-1);
        dataSource.setConnectionTimeout(3000);
        return new VectorDataSource(dataSource);
    }

    @Bean
    @ConditionalOnProperty(prefix = "ebook.vector", name = "enabled", havingValue = "false", matchIfMissing = true)
    public EbookVectorClient disabledEbookVectorClient() {
        return new DisabledEbookVectorClient();
    }

    // 테이블과 HNSW 인덱스가 없으면 만듭니다(initializeSchema). 코사인 거리로 비교합니다.
    private static VectorStore connect(EbookVectorProperties properties, EmbeddingModel embeddingModel,
            VectorDataSource vectorDataSource) {
        PgVectorStore store = PgVectorStore.builder(new JdbcTemplate(vectorDataSource.dataSource()), embeddingModel)
                .vectorTableName(properties.table())
                .dimensions(properties.dimensions())
                .distanceType(PgVectorStore.PgDistanceType.COSINE_DISTANCE)
                .indexType(PgVectorStore.PgIndexType.HNSW)
                .initializeSchema(true)
                .build();
        try {
            store.afterPropertiesSet();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return store;
    }

    public record VectorDataSource(HikariDataSource dataSource) {

        public void close() {
            dataSource.close();
        }
    }
}
