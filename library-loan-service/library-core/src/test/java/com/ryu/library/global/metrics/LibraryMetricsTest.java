package com.ryu.library.global.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LibraryMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final LibraryMetrics metrics = new LibraryMetrics(registry);

    @Test
    @DisplayName("대출은 예약 수령 여부별로 따로 센다")
    void loanCreated_예약여부별() {
        // when
        metrics.loanCreated(false);
        metrics.loanCreated(false);
        metrics.loanCreated(true);

        // then
        assertThat(registry.get("library.loan.created").tag("reserved", "false").counter().count()).isEqualTo(2);
        assertThat(registry.get("library.loan.created").tag("reserved", "true").counter().count()).isEqualTo(1);
    }

    @Test
    @DisplayName("반납은 연체 여부별로 따로 세어, 합치면 전체 반납 수가 된다")
    void loanReturned_연체여부별() {
        // when
        metrics.loanReturned(false);
        metrics.loanReturned(true);
        metrics.loanReturned(false);

        // then
        assertThat(registry.get("library.loan.returned").tag("overdue", "true").counter().count()).isEqualTo(1);
        assertThat(registry.get("library.loan.returned").counters().stream().mapToDouble(c -> c.count()).sum()).isEqualTo(3);
    }

    @Test
    @DisplayName("예약 수와 검색 대체 횟수를 센다")
    void 예약_검색대체() {
        // when
        metrics.reservationCreated();
        metrics.searchFallback();
        metrics.searchFallback();

        // then
        assertThat(registry.get("library.reservation.created").counter().count()).isEqualTo(1);
        assertThat(registry.get("library.search.fallback").counter().count()).isEqualTo(2);
    }
}
