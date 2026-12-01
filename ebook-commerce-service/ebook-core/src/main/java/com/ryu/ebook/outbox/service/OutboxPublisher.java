package com.ryu.ebook.outbox.service;

import com.ryu.ebook.outbox.domain.OutboxEvent;
import com.ryu.ebook.outbox.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * 이벤트를 아웃박스에 저장합니다. 여기서는 Kafka로 보내지 않습니다. 보내는 일은 발행기(OutboxRelay)가 합니다.
 *
 * 전파 옵션이 MANDATORY인 이유: 이 메서드는 반드시 업무 데이터를 바꾸는 트랜잭션 안에서 불려야 합니다.
 * 그래야 "전자책은 바뀌었는데 이벤트는 없다"거나 "이벤트는 있는데 전자책 변경은 롤백됐다"는 일이 생기지 않습니다.
 * 트랜잭션 없이 부르면 새로 만들지 않고 예외를 던져, 잘못 쓴 곳을 바로 알 수 있게 합니다.
 */
@Service
@RequiredArgsConstructor
public class OutboxPublisher {

    // 이벤트 본문은 단순한 record라 기본 설정의 매퍼로 충분합니다. 웹 계층의 매퍼 빈에 기대지 않아 core만으로도 동작합니다.
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final OutboxEventRepository outboxEventRepository;

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent publish(String topic, Long aggregateId, String eventType, Object payload) {
        return outboxEventRepository.save(
                OutboxEvent.pending(topic, aggregateId, eventType, JSON.writeValueAsString(payload)));
    }
}
