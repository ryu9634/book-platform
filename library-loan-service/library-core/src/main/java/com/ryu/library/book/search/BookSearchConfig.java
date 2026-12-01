package com.ryu.library.book.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// library.search.enabled 값에 따라 실제 검색 엔진 구현과 "꺼짐" 구현 중 하나를 등록합니다.
@Configuration
@EnableConfigurationProperties(BookSearchProperties.class)
public class BookSearchConfig {

    @Bean
    @ConditionalOnProperty(prefix = "library.search", name = "enabled", havingValue = "true")
    public BookSearchClient elasticsearchBookSearchClient(ElasticsearchClient client, BookSearchProperties properties) {
        return new ElasticsearchBookSearchClient(client, properties);
    }

    @Bean
    @ConditionalOnProperty(prefix = "library.search", name = "enabled", havingValue = "false", matchIfMissing = true)
    public BookSearchClient disabledBookSearchClient() {
        return new DisabledBookSearchClient();
    }
}
