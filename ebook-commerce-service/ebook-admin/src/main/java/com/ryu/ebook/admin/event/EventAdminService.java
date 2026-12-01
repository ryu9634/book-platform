package com.ryu.ebook.admin.event;

import com.ryu.ebook.outbox.domain.OutboxStatus;
import com.ryu.ebook.outbox.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

// 관리자 화면에서 이벤트 처리 현황을 보고 DLT를 다시 처리합니다.
@Slf4j
@Service
@RequiredArgsConstructor
public class EventAdminService {

    private final OutboxEventRepository outboxEventRepository;
    // 이벤트를 끈 환경(ebook.event.enabled=false)에는 재처리기가 없습니다.
    private final ObjectProvider<DeadLetterReplayer> deadLetterReplayer;

    public EventStatusResponse status() {
        DeadLetterReplayer replayer = deadLetterReplayer.getIfAvailable();
        return new EventStatusResponse(replayer != null,
                outboxEventRepository.countByStatus(OutboxStatus.PENDING),
                outboxEventRepository.countByStatus(OutboxStatus.PUBLISHED),
                replayer == null ? null : backlog(replayer));
    }

    // 다시 보낸 이벤트 수를 돌려줍니다. 이벤트를 끈 환경에서는 할 일이 없어 0입니다.
    public int replayDeadLetters() {
        DeadLetterReplayer replayer = deadLetterReplayer.getIfAvailable();
        return replayer == null ? 0 : replayer.replay();
    }

    // Kafka가 죽어 있어도 화면은 떠야 하므로 예외를 넘기지 않습니다.
    private Long backlog(DeadLetterReplayer replayer) {
        try {
            return replayer.backlog();
        } catch (DeadLetterReplayException e) {
            log.warn("dead letter backlog unavailable. cause={}", e.getCause().getClass().getSimpleName());
            return null;
        }
    }
}
