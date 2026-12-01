package com.ryu.ebook.admin.event;

/**
 * 이벤트 처리 현황.
 *
 * @param enabled     이벤트(아웃박스 + Kafka)를 쓰는지. false면 커밋 직후에 바로 색인합니다.
 * @param pending     아직 Kafka로 보내지 못한 이벤트 수
 * @param published   보냈고 아직 정리되지 않은 이벤트 수
 * @param deadLetters 처리에 실패해 DLT에 쌓여 있고 아직 다시 보내지 않은 이벤트 수. Kafka에 붙지 못해 알 수 없으면 null
 */
public record EventStatusResponse(boolean enabled, long pending, long published, Long deadLetters) {

    public boolean kafkaUnavailable() {
        return enabled && deadLetters == null;
    }

    public boolean hasDeadLetters() {
        return deadLetters != null && deadLetters > 0;
    }
}
