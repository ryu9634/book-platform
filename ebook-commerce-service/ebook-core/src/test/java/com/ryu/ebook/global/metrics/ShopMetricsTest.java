package com.ryu.ebook.global.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ShopMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final ShopMetrics metrics = new ShopMetrics(registry);

    @Test
    @DisplayName("주문 수는 결제 수단과 쿠폰 사용 여부로 나눠 센다")
    void orderCreated_태그별집계() {
        // when
        metrics.orderCreated("KAKAOPAY", true);
        metrics.orderCreated("KAKAOPAY", true);
        metrics.orderCreated("MOCK", false);

        // then
        assertThat(registry.get("ebook.order.created").tag("method", "KAKAOPAY").tag("coupon", "true").counter().count())
                .isEqualTo(2);
        assertThat(registry.get("ebook.order.created").tag("method", "MOCK").tag("coupon", "false").counter().count())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("결제는 승인과 실패를 같은 지표의 outcome 태그로 나눠 센다. 실패율을 한 지표로 계산할 수 있다")
    void payment_결과별집계() {
        // when
        metrics.paymentApproved("MOCK");
        metrics.paymentApproved("MOCK");
        metrics.paymentFailed("MOCK");

        // then
        assertThat(registry.get("ebook.payment").tag("outcome", "approved").counter().count()).isEqualTo(2);
        assertThat(registry.get("ebook.payment").tag("outcome", "failed").counter().count()).isEqualTo(1);
    }

    @Test
    @DisplayName("외부 호출 시간은 메서드와 성공 여부로 나눠 횟수와 합계를 남긴다")
    void externalCall_시간기록() {
        // when
        metrics.externalCall("KakaoPayClient.approve(..)", true, Duration.ofMillis(120));
        metrics.externalCall("KakaoPayClient.approve(..)", true, Duration.ofMillis(80));
        metrics.externalCall("KakaoPayClient.approve(..)", false, Duration.ofMillis(3000));

        // then
        Timer success = registry.get("ebook.external.call").tag("outcome", "success").timer();
        assertThat(success.count()).isEqualTo(2);
        assertThat(success.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(200);
        assertThat(registry.get("ebook.external.call").tag("outcome", "failure").timer().count()).isEqualTo(1);
    }

    @Test
    @DisplayName("검색 대체 횟수는 어느 쪽이 죽었는지(키워드, 벡터)로 나눠 센다")
    void searchFallback_엔진별집계() {
        // when
        metrics.searchFallback("keyword");
        metrics.searchFallback("vector");
        metrics.searchFallback("vector");

        // then
        assertThat(registry.get("ebook.search.fallback").tag("engine", "keyword").counter().count()).isEqualTo(1);
        assertThat(registry.get("ebook.search.fallback").tag("engine", "vector").counter().count()).isEqualTo(2);
    }
}
