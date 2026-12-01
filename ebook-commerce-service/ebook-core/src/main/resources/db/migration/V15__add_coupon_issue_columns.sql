-- 쿠폰 발급 기능(v2)에 필요한 컬럼. 발급 수량 제한(선착순)과 발급 중지 상태를 둡니다.
-- ISSUE_LIMIT이 NULL이면 수량 제한이 없습니다. ISSUED_COUNT는 발급할 때 쿠폰 행을 잠그고 올립니다.
ALTER TABLE COUPON ADD (
    ISSUE_LIMIT   NUMBER(10),
    ISSUED_COUNT  NUMBER(10)    DEFAULT 0 NOT NULL,
    STATUS        VARCHAR2(20)  DEFAULT 'ACTIVE' NOT NULL
        CONSTRAINT CK_COUPON_STATUS CHECK (STATUS IN ('ACTIVE', 'STOPPED'))
);
