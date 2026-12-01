package com.ryu.ebook.global.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class TimeIdCursorTest {

    @Test
    @DisplayName("인코딩한 커서를 디코딩하면 같은 시각(마이크로초 포함)과 ID가 나온다")
    void decode_인코딩한값_원래값() {
        // given
        TimeIdCursor cursor = new TimeIdCursor(LocalDateTime.of(2026, 11, 3, 10, 0, 0, 123_456_000), 42L);

        // when
        TimeIdCursor decoded = TimeIdCursor.decode(cursor.encode());

        // then
        assertThat(decoded).isEqualTo(cursor);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    @DisplayName("커서가 비어 있으면 첫 페이지를 뜻하는 null을 돌려준다")
    void decode_빈값_null(String cursor) {
        // when, then
        assertThat(TimeIdCursor.decode(cursor)).isNull();
    }

    // Base64 값은 차례로 "noseparator", "2026-11-03T10:00|abc", "not-a-date|1"입니다.
    @ParameterizedTest
    @ValueSource(strings = {"%%%", "bm9zZXBhcmF0b3I", "MjAyNi0xMS0wM1QxMDowMHxhYmM", "bm90LWEtZGF0ZXwx"})
    @DisplayName("Base64가 아니거나 구분자·ID·시각 형식이 틀린 커서는 400 오류다")
    void decode_깨진값_예외(String cursor) {
        // when, then
        assertThatThrownBy(() -> TimeIdCursor.decode(cursor))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    @DisplayName("한 건 더 조회된 목록은 size만큼만 담고 마지막 행으로 다음 커서를 만든다")
    void cursorResponse_한건더있음_다음커서() {
        // given
        List<TimeIdCursor> rows = List.of(at(3), at(2), at(1));

        // when
        CursorResponse<TimeIdCursor> response = CursorResponse.of(rows, 2, row -> row);

        // then
        assertThat(response.content()).containsExactly(at(3), at(2));
        assertThat(response.hasNext()).isTrue();
        assertThat(TimeIdCursor.decode(response.nextCursor())).isEqualTo(at(2));
    }

    @Test
    @DisplayName("조회된 건수가 size 이하면 마지막 페이지라 다음 커서가 없다")
    void cursorResponse_마지막페이지_커서없음() {
        // when
        CursorResponse<TimeIdCursor> response = CursorResponse.of(List.of(at(2), at(1)), 2, row -> row);

        // then
        assertThat(response.content()).hasSize(2);
        assertThat(response.hasNext()).isFalse();
        assertThat(response.nextCursor()).isNull();
    }

    private TimeIdCursor at(long id) {
        return new TimeIdCursor(LocalDateTime.of(2026, 11, 3, 10, 0), id);
    }
}
