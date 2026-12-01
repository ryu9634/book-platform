package com.ryu.ebook.global.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 업무 지표를 한곳에서 기록합니다. 로그는 "무슨 일이 있었나"를, 지표는 "얼마나 자주, 얼마나 오래"를 봅니다.
 * 지표 이름과 태그를 여기에 모아 두어 서비스 코드에는 metrics.orderCreated(...) 같은 한 줄만 남깁니다.
 *
 * 태그에는 값의 가짓수가 정해진 것만 씁니다(결제 수단, 성공 여부, 메서드 이름). 주문번호나 회원 ID처럼
 * 끝없이 늘어나는 값을 태그로 쓰면 태그 조합마다 시계열이 하나씩 생겨 지표 저장소가 감당하지 못합니다.
 *
 * 지표를 내보내는 앱(Actuator)에서는 그 앱의 MeterRegistry를 쓰고, 없으면(core 단독 테스트) 버려지는 메모리 레지스트리를 씁니다.
 */
@Component
public class ShopMetrics {

    private final MeterRegistry registry;

    @Autowired
    public ShopMetrics(ObjectProvider<MeterRegistry> registry) {
        this(registry.getIfAvailable(SimpleMeterRegistry::new));
    }

    public ShopMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void orderCreated(String paymentMethod, boolean withCoupon) {
        Counter.builder("ebook.order.created")
                .description("만들어진 주문 수")
                .tag("method", paymentMethod)
                .tag("coupon", String.valueOf(withCoupon))
                .register(registry).increment();
    }

    public void paymentApproved(String paymentMethod) {
        payment(paymentMethod, "approved");
    }

    public void paymentFailed(String paymentMethod) {
        payment(paymentMethod, "failed");
    }

    // 검색 엔진이나 벡터 저장소를 쓰지 못해 다른 방법으로 넘어간 횟수. 이 값이 오르면 그쪽에 장애가 있다는 신호입니다.
    public void searchFallback(String engine) {
        Counter.builder("ebook.search.fallback")
                .description("검색 엔진을 쓰지 못해 다른 방법으로 넘어간 횟수")
                .tag("engine", engine)
                .register(registry).increment();
    }

    // 외부 호출(PG, AI 모델, 카카오페이)의 소요 시간. outcome으로 성공과 실패를 나눠 봅니다.
    public void externalCall(String method, boolean success, Duration elapsed) {
        Timer.builder("ebook.external.call")
                .description("외부 호출 소요 시간")
                .tag("method", method)
                .tag("outcome", success ? "success" : "failure")
                .register(registry).record(elapsed);
    }

    private void payment(String paymentMethod, String outcome) {
        Counter.builder("ebook.payment")
                .description("결제 승인 결과 수")
                .tag("method", paymentMethod)
                .tag("outcome", outcome)
                .register(registry).increment();
    }
}
