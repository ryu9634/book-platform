# 전자책 검색용 Elasticsearch. 한국어 형태소 분석기(Nori)는 기본 이미지에 없어 플러그인을 설치한 이미지를 만듭니다.
# 버전은 Spring Boot가 관리하는 Elasticsearch Java 클라이언트 버전과 맞춥니다.
FROM elasticsearch:9.4.8
RUN bin/elasticsearch-plugin install --batch analysis-nori
