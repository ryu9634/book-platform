package com.ryu.ebook.payment.kakaopay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * @Retryable이 실제로 적용되는지 확인합니다. 재시도는 프록시가 하므로 스프링이 만든 빈을 통해 불러야 합니다.
 * DB나 다른 자동 구성 없이 카카오페이 설정만 올리고, 아무도 듣지 않는 포트로 보내 연결 실패를 만듭니다.
 */
@SpringBootTest(classes = {KakaoPayConfig.class, KakaoPayRetryTest.CountingConfig.class}, properties = {
        "ebook.kakaopay.secret-key=test-secret-key",
        "ebook.kakaopay.base-url=http://localhost:1",
        "ebook.kakaopay.connect-timeout=500ms"})
class KakaoPayRetryTest {

    static final AtomicInteger ATTEMPTS = new AtomicInteger();

    @Autowired KakaoPayClient client;

    @Configuration
    static class CountingConfig {

        // 요청을 보내려 할 때마다 셉니다. 연결에 실패해도 시도 횟수는 남습니다.
        @Bean
        RestClient.Builder restClientBuilder() {
            return RestClient.builder().requestInterceptor((request, body, execution) -> {
                ATTEMPTS.incrementAndGet();
                return execution.execute(request, body);
            });
        }
    }

    @BeforeEach
    void setUp() {
        ATTEMPTS.set(0);
    }

    @Test
    @DisplayName("연결하지 못하면 두 번 더 시도하고(모두 세 번), 그래도 안 되면 연결 실패를 알린다")
    void 연결실패_세번시도() {
        // when, then
        assertThatThrownBy(() -> client.cancel("T1", 9000)).isInstanceOf(KakaoPayConnectException.class);
        assertThat(ATTEMPTS.get()).isEqualTo(3);
    }
}
