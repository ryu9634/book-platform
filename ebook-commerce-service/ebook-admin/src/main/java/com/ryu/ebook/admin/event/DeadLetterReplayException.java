package com.ryu.ebook.admin.event;

// DLT를 읽거나 원래 토픽으로 다시 보내지 못했습니다(대개 Kafka에 붙지 못한 경우).
public class DeadLetterReplayException extends RuntimeException {

    public DeadLetterReplayException(String message, Throwable cause) {
        super(message, cause);
    }
}
