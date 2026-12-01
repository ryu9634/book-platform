-- 쿠폰 할인은 주문 전체에 적용되지만 환불은 항목 단위라, 주문할 때 할인액을 항목별로 나눠 적어 둡니다.
-- 항목을 환불할 때 돌려주는 금액은 PRICE_SNAPSHOT - DISCOUNT_AMOUNT 입니다.
ALTER TABLE ORDER_ITEM ADD DISCOUNT_AMOUNT NUMBER(12) DEFAULT 0 NOT NULL;
