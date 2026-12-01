package com.ryu.ebook.ebook.event;

/**
 * 전자책이 등록되거나 바뀌었다는 이벤트. 검색 색인과 임베딩이 이 이벤트를 받아 따라갑니다.
 * 바뀐 내용을 싣지 않고 ID만 싣습니다. 받은 쪽이 DB에서 지금 값을 다시 읽으므로,
 * 이벤트가 늦게 오거나 두 번 와도 항상 최신 내용으로 색인됩니다.
 */
public record EbookChangedEvent(Long ebookId) {

    public static final String TOPIC = "ebook-event";
    public static final String TYPE = "EBOOK_CHANGED";
}
