package com.ryu.ebook.admin.event;

import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.event.EbookChangedEvent;
import com.ryu.ebook.outbox.service.OutboxPublisher;
import lombok.RequiredArgsConstructor;

/**
 * 변경을 아웃박스에 이벤트로 저장합니다. 전자책 변경과 한 트랜잭션이라 둘 다 저장되거나 둘 다 취소됩니다.
 * 색인은 이 요청 안에서 하지 않습니다. 발행기가 Kafka로 보내고 컨슈머가 받아서 합니다.
 * 그래서 검색 엔진이나 임베딩 모델이 느리거나 죽어 있어도 관리자의 저장은 바로 끝나고, 색인은 나중에라도 반드시 따라갑니다.
 */
@RequiredArgsConstructor
public class OutboxEbookChangeNotifier implements EbookChangeNotifier {

    private final OutboxPublisher outboxPublisher;

    @Override
    public void changed(Ebook ebook) {
        outboxPublisher.publish(EbookChangedEvent.TOPIC, ebook.getId(), EbookChangedEvent.TYPE,
                new EbookChangedEvent(ebook.getId()));
    }
}
