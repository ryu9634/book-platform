package com.ryu.ebook.admin.event;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 전자책 변경 이벤트 설정.
 *
 * @param enabled       true면 변경을 아웃박스에 저장하고 Kafka로 전달합니다. false면 Kafka 없이 커밋 직후에 바로 색인합니다.
 * @param relayBatch    발행기가 한 번에 읽는 이벤트 수
 * @param sendTimeout   Kafka가 받았다고 답할 때까지 기다리는 시간
 * @param retryInterval 컨슈머가 처리에 실패했을 때 다시 시도하기까지의 간격
 * @param maxRetries    이 횟수만큼 다시 시도해도 실패하면 DLT로 보냅니다
 * @param outboxRetention 발행을 마친 아웃박스 이벤트를 지우지 않고 남겨 두는 기간
 */
@ConfigurationProperties(prefix = "ebook.event")
public record EbookEventProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("100") int relayBatch,
        @DefaultValue("5s") Duration sendTimeout,
        @DefaultValue("1s") Duration retryInterval,
        @DefaultValue("3") int maxRetries,
        @DefaultValue("7d") Duration outboxRetention) {
}
