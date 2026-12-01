package com.ryu.ebook.admin.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.ryu.ebook.outbox.domain.OutboxStatus;
import com.ryu.ebook.outbox.repository.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class EventAdminServiceTest {

    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<DeadLetterReplayer> provider = mock(ObjectProvider.class);
    private final DeadLetterReplayer replayer = mock(DeadLetterReplayer.class);
    private final EventAdminService service = new EventAdminService(repository, provider);

    @BeforeEach
    void setUp() {
        given(repository.countByStatus(OutboxStatus.PENDING)).willReturn(2L);
        given(repository.countByStatus(OutboxStatus.PUBLISHED)).willReturn(30L);
    }

    @Test
    @DisplayName("이벤트를 쓰는 환경이면 아웃박스 건수와 DLT에 남은 건수를 함께 보여 준다")
    void status_이벤트사용() {
        // given
        given(provider.getIfAvailable()).willReturn(replayer);
        given(replayer.backlog()).willReturn(4L);

        // when, then
        assertThat(service.status()).isEqualTo(new EventStatusResponse(true, 2, 30, 4L));
    }

    @Test
    @DisplayName("Kafka에 붙지 못해도 현황은 예외 없이 나오고, DLT 건수만 알 수 없음으로 표시된다")
    void status_Kafka장애() {
        // given
        given(provider.getIfAvailable()).willReturn(replayer);
        given(replayer.backlog()).willThrow(new DeadLetterReplayException("실패", new RuntimeException("timeout")));

        // when
        EventStatusResponse status = service.status();

        // then
        assertThat(status.deadLetters()).isNull();
        assertThat(status.kafkaUnavailable()).isTrue();
        assertThat(status.pending()).isEqualTo(2);
    }

    @Test
    @DisplayName("이벤트를 끈 환경이면 재처리기가 없어 다시 보낼 것도 없다")
    void 이벤트끔() {
        // given
        given(provider.getIfAvailable()).willReturn(null);

        // when, then
        assertThat(service.status()).isEqualTo(new EventStatusResponse(false, 2, 30, null));
        assertThat(service.status().kafkaUnavailable()).isFalse();
        assertThat(service.replayDeadLetters()).isZero();
    }
}
