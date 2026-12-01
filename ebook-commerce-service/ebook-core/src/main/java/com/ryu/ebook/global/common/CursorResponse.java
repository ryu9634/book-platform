package com.ryu.ebook.global.common;

import java.util.List;
import java.util.function.Function;

/**
 * 커서 방식 목록 응답. 전체 건수와 페이지 번호가 없고, 다음 요청에 넘길 nextCursor만 있습니다.
 * 마지막 페이지면 nextCursor는 null입니다.
 */
public record CursorResponse<T>(List<T> content, String nextCursor, boolean hasNext) {

    // rows는 size보다 한 건 더 조회한 결과입니다. 한 건이 더 왔으면 다음 페이지가 있다는 뜻이라 count 쿼리가 필요 없습니다.
    public static <T> CursorResponse<T> of(List<T> rows, int size, Function<T, TimeIdCursor> cursorOf) {
        if (rows.size() <= size) {
            return new CursorResponse<>(rows, null, false);
        }
        List<T> content = List.copyOf(rows.subList(0, size));
        return new CursorResponse<>(content, cursorOf.apply(content.get(size - 1)).encode(), true);
    }
}
