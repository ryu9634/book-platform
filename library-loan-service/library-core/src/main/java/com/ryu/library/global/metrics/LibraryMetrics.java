package com.ryu.library.global.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 업무 지표를 한곳에서 기록합니다. 로그는 "무슨 일이 있었나"를, 지표는 "얼마나 자주"를 봅니다.
 * 지표 이름과 태그를 여기에 모아 두어 서비스 코드에는 metrics.loanCreated(...) 같은 한 줄만 남깁니다.
 *
 * 태그에는 값의 가짓수가 정해진 것만 씁니다(예약 여부, 연체 여부). 회원 ID나 도서 ID처럼 끝없이 늘어나는 값을
 * 태그로 쓰면 태그 조합마다 시계열이 하나씩 생겨 지표 저장소가 감당하지 못합니다.
 *
 * 지표를 내보내는 앱(Actuator)에서는 그 앱의 MeterRegistry를 쓰고, 없으면(core 단독 테스트) 버려지는 메모리 레지스트리를 씁니다.
 * 트랜잭션이 롤백돼도 이미 올린 숫자는 내려가지 않으므로, 서비스는 저장까지 끝난 뒤에 기록합니다.
 */
@Component
public class LibraryMetrics {

    private final MeterRegistry registry;

    @Autowired
    public LibraryMetrics(ObjectProvider<MeterRegistry> registry) {
        this(registry.getIfAvailable(SimpleMeterRegistry::new));
    }

    public LibraryMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    // byReservation: 예약해 두고 보관 중이던 권을 빌렸는지
    public void loanCreated(boolean byReservation) {
        Counter.builder("library.loan.created")
                .description("대출 수")
                .tag("reserved", String.valueOf(byReservation))
                .register(registry).increment();
    }

    // 같은 지표에 연체 여부를 태그로 달아, 반납 중 연체 비율을 바로 계산할 수 있게 합니다.
    public void loanReturned(boolean overdue) {
        Counter.builder("library.loan.returned")
                .description("반납 수")
                .tag("overdue", String.valueOf(overdue))
                .register(registry).increment();
    }

    public void reservationCreated() {
        Counter.builder("library.reservation.created")
                .description("예약 수")
                .register(registry).increment();
    }

    // 검색 엔진을 쓰지 못해 DB 검색으로 넘어간 횟수. 이 값이 오르면 검색 엔진에 장애가 있다는 신호입니다.
    public void searchFallback() {
        Counter.builder("library.search.fallback")
                .description("검색 엔진을 쓰지 못해 DB 검색으로 넘어간 횟수")
                .register(registry).increment();
    }
}
