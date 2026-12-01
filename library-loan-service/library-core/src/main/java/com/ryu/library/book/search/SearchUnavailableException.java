package com.ryu.library.book.search;

// 검색 엔진을 쓸 수 없음(꺼져 있음, 연결 실패, 오류 응답). 부른 쪽은 이 예외를 받으면 DB 검색으로 넘어갑니다.
public class SearchUnavailableException extends RuntimeException {

    public SearchUnavailableException(String message) {
        super(message);
    }

    public SearchUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
