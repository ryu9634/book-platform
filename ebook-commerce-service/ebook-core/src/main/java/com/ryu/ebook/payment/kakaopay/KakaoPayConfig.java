package com.ryu.ebook.payment.kakaopay;

import java.net.http.HttpClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.web.client.RestClient;

// 카카오페이 호출 설정. 결제 요청이 느린 PG에 오래 묶이지 않도록 연결과 응답 제한 시간을 겁니다.
// @EnableResilientMethods: Spring 7에 들어온 @Retryable을 켭니다(별도 라이브러리 없이).
@Configuration
@EnableResilientMethods
@EnableConfigurationProperties(KakaoPayProperties.class)
public class KakaoPayConfig {

    @Bean
    public KakaoPayClient kakaoPayClient(RestClient.Builder builder, KakaoPayProperties properties) {
        // HTTP/1.1로 고정합니다. JDK 클라이언트의 기본값(HTTP/2)은 평문 HTTP 서버에 업그레이드 요청을 먼저 보내는데,
        // 이 과정에서 같은 POST가 두 번 나가는 것을 테스트에서 확인했습니다. 결제 요청은 두 번 나가면 안 됩니다.
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        return new KakaoPayClient(builder.baseUrl(properties.baseUrl()).requestFactory(requestFactory).build(), properties);
    }
}
