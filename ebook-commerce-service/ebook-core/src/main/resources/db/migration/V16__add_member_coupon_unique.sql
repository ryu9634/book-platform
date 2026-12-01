-- 한 회원은 같은 쿠폰을 한 번만 받습니다. 발급 서비스가 먼저 확인하지만, 동시 요청은 이 제약이 마지막으로 막습니다.
ALTER TABLE MEMBER_COUPON ADD CONSTRAINT UK_MEMBER_COUPON_COUPON_ID_MEMBER_ID UNIQUE (COUPON_ID, MEMBER_ID);
