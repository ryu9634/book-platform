package com.ryu.ebook.ebook.vector;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 챗봇 의미 검색용 벡터 저장소(PostgreSQL + pgvector) 설정.
 * 서비스의 다른 데이터는 Oracle에 있고, 여기에는 전자책 소개의 임베딩만 둡니다.
 *
 * @param enabled             false면 의미 검색을 쓰지 않습니다(색인도 하지 않음).
 * @param url                 벡터 저장소 JDBC 주소
 * @param table               벡터 테이블 이름
 * @param dimensions          임베딩 차원. 임베딩 모델이 내는 벡터 길이와 같아야 합니다(bge-m3는 1024).
 *                            모델을 바꿔 차원이 달라지면 테이블을 지우고 다시 색인해야 합니다.
 * @param similarityThreshold 이 값보다 덜 비슷한 책은 결과에서 뺍니다(0~1, 코사인 유사도).
 */
@ConfigurationProperties(prefix = "ebook.vector")
public record EbookVectorProperties(
        @DefaultValue("false") boolean enabled,
        String url,
        String username,
        String password,
        @DefaultValue("ebook_vector") String table,
        @DefaultValue("1024") int dimensions,
        @DefaultValue("0.5") double similarityThreshold) {
}
