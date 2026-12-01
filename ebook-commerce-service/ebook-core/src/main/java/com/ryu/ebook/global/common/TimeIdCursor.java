package com.ryu.ebook.global.common;

import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Base64;

/**
 * "시각 내림차순, 같은 시각이면 ID 내림차순" 목록에서 마지막으로 본 행의 위치입니다.
 * 시각만 쓰면 같은 시각의 행이 페이지 사이에서 빠지거나 겹치므로 ID를 함께 둡니다.
 * 클라이언트에는 Base64 문자열로만 내보내 내부 형식에 기대지 않게 합니다.
 */
public record TimeIdCursor(LocalDateTime time, Long id) {

    private static final String SEPARATOR = "|";

    public String encode() {
        String raw = time + SEPARATOR + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    // 비어 있으면 첫 페이지(null)입니다. 형식이 깨진 값은 400으로 돌려줍니다.
    public static TimeIdCursor decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int separator = raw.lastIndexOf(SEPARATOR);
            if (separator < 0) {
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
            }
            return new TimeIdCursor(LocalDateTime.parse(raw.substring(0, separator)),
                    Long.valueOf(raw.substring(separator + 1)));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            // Base64, 숫자, 날짜 형식 오류. 클라이언트가 값을 고쳐 보낸 경우라 400으로 응답합니다.
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }
}
