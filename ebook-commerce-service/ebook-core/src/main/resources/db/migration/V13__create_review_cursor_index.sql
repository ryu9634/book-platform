-- 리뷰 목록 API가 커서 방식((CREATED_AT, REVIEW_ID) 내림차순)으로 바뀌어 정렬 순서와 같은 인덱스를 만듭니다.
-- REVIEW_ID까지 들어 있어야 같은 시각의 리뷰도 인덱스 순서대로 읽고 정렬 작업을 하지 않습니다.
CREATE INDEX IDX_REVIEW_EBOOK_ID_CREATED_AT_ID ON REVIEW (EBOOK_ID, CREATED_AT DESC, REVIEW_ID DESC);
