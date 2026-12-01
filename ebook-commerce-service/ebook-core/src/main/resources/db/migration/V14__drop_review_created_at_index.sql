-- V13의 인덱스가 앞 두 컬럼(EBOOK_ID, CREATED_AT DESC)을 그대로 포함하므로 기존 인덱스는 지웁니다.
DROP INDEX IDX_REVIEW_EBOOK_ID_CREATED_AT;
