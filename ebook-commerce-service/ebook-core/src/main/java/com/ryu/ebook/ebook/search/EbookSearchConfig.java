package com.ryu.ebook.ebook.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// ebook.search.enabled 값에 따라 실제 검색 엔진 구현과 "꺼짐" 구현 중 하나를 등록합니다.
@Configuration
@EnableConfigurationProperties(EbookSearchProperties.class)
public class EbookSearchConfig {

    @Bean
    @ConditionalOnProperty(prefix = "ebook.search", name = "enabled", havingValue = "true")
    public EbookSearchClient elasticsearchEbookSearchClient(ElasticsearchClient client, EbookSearchProperties properties) {
        return new ElasticsearchEbookSearchClient(client, properties);
    }

    @Bean
    @ConditionalOnProperty(prefix = "ebook.search", name = "enabled", havingValue = "false", matchIfMissing = true)
    public EbookSearchClient disabledEbookSearchClient() {
        return new DisabledEbookSearchClient();
    }
}
