# 전체 구조

## 1. 컨테이너 구성

```
┌─────────── library-loan-service ───────────┐   ┌────────── ebook-commerce-service ──────────┐
│ library-user (8081)   library-admin (9081) │   │ ebook-user (8082)     ebook-admin (9082)   │
│ 회원 화면 + API        관리자 화면 + API     │   │ 회원 화면 + API        관리자 화면 + API     │
│        └──────── library-core ────────┘    │   │        └──────── ebook-core ────────┘      │
│   엔티티, Repository, 도메인 규칙, Flyway    │   │   엔티티, Repository, 도메인 규칙, Flyway    │
└──────────────────────┬─────────────────────┘   └──────────────────────┬─────────────────────┘
                       │ jdbc (LIBRARY 스키마)                            │ jdbc (EBOOK 스키마)
                       ▼                                                  ▼
┌──────────────────────────────────────────────────────────────────────────────────────────┐
│ oracle-db (1521)  gvenzl/oracle-free:23-slim                                             │
│   사용자 LIBRARY / 사용자 EBOOK  (스키마 분리, 서로 접근 불가)                              │
└──────────────────────────────────────────────────────────────────────────────────────────┘
```

- 위 그림은 앱과 DB만 나타냅니다. Redis와 Elasticsearch는 두 서비스가 함께 쓰고, Kafka, pgvector, Ollama는 ebook 서비스만 씁니다(5절).
- 서비스마다 회원용(user)과 관리자용(admin) 앱을 따로 띄웁니다. 포트, 배포, Security 설정이 서로 독립적입니다.
  관리자 포트(9xxx)는 운영 환경에서 사내망이나 VPN에서만 열어 외부 노출을 막는 것을 전제로 합니다.
- 같은 서비스의 user, admin 앱은 같은 스키마를 쓰고 core 모듈(엔티티, Repository, 마이그레이션)을 공유합니다.
- DB는 Oracle 인스턴스 하나에 스키마 2개로 분리합니다.
  MacBook에서 Oracle 컨테이너 2개는 메모리 부담이 크고, 실무에서도 "인스턴스는 공유하고 스키마로 격리"하는 경우가 많습니다.
- 두 서비스(library, ebook)는 DB를 공유하지 않고 회원 테이블도 각자 가집니다. 서로 필요한 정보는 공개 API로만 주고받습니다.
  - 지금 있는 서비스 간 호출은 하나입니다: ebook 회원 앱 → library 회원 앱 `GET /api/v1/books/popular` (아래 6절)
- 로컬 개발 방식은 두 가지입니다.
  - 기능 개발: 인프라(Oracle, Redis, Elasticsearch, Kafka, pgvector, Ollama)만 Docker로 띄우고(`docker compose up -d`) 앱은 IDE나 `bootRun`으로 실행합니다.
  - 전체 실행: `docker compose --profile app up -d --build`로 인프라와 앱 4개를 모두 컨테이너로 띄웁니다.
- 앱 이미지는 서비스마다 Dockerfile 하나로 만들고 `MODULE` 빌드 인자로 user, admin을 구분합니다.
  - 멀티 스테이지 빌드: JDK로 jar를 만들고 실행 이미지에는 JRE와 jar 계층만 담습니다.
  - 계층형 jar: 의존성과 코드 계층을 나눠 코드만 바뀌면 의존성 계층을 재사용합니다.
  - 앱은 root가 아닌 `app` 사용자로 실행합니다.
- 컨테이너 안의 앱은 `docker` 프로필로 실행하고, DB 주소는 compose 서비스 이름(`oracle-db`), 비밀번호는 `.env` 값을 환경 변수로 받습니다.
  로컬 비밀번호가 든 `application-local.yml`은 jar와 이미지에 들어가지 않습니다.

## 2. 기술 스택 (두 서비스 공통)

| 구분 | 선택 | 비고 |
|---|---|---|
| Language | Java 21 (LTS) | 가상 스레드 사용 가능. Spring AI의 LLM 호출처럼 오래 기다리는 I/O에 유리 |
| Framework | Spring Boot 4.1.x, Spring MVC | Spring Framework 7, Hibernate 7, Jackson 3 |
| View | Thymeleaf + Thymeleaf Layout Dialect | 간단한 화면 |
| ORM | Spring Data JPA (Hibernate) | 복잡한 조회는 QueryDSL 또는 JPQL |
| DB | Oracle 23 Free (Docker) | ID는 SEQUENCE 전략 |
| Migration | Flyway (`spring-boot-starter-flyway`, `flyway-database-oracle`) | 서비스별 스키마에 각자 적용, `ddl-auto: validate` |
| Security | Spring Security | 화면: 세션(Form Login), API: JWT. SecurityFilterChain 2개로 분리 |
| Session | Spring Session + Redis 7 (두 서비스) | 화면 로그인 세션을 Redis에 저장. 한 계정 한 로그인 |
| Cache | Spring Cache + Redis (ebook 회원 앱) | 메인 화면 목록, 분류. 관리자 앱이 변경 후 삭제 |
| Search | Elasticsearch 9 + Nori (두 서비스) | 도서·전자책 검색. 공식 Java 클라이언트. 실패하면 DB 검색으로 대체 |
| Metrics | Spring Boot Actuator, Micrometer (두 서비스) | 상태 확인, Prometheus 형식 지표, 업무 지표 |
| Event | Apache Kafka 4 (KRaft), 트랜잭션 아웃박스 (ebook 서비스) | 전자책 변경 → 검색 색인·임베딩 갱신. 재시도 후 DLT |
| Vector | PostgreSQL 17 + pgvector, Spring AI `PgVectorStore`, Ollama `bge-m3` (ebook 서비스) | 챗봇의 의미 검색(RAG). 전자책 임베딩만 저장 |
| Validation | spring-boot-starter-validation | |
| API 문서 | springdoc-openapi | /swagger-ui.html |
| Test | JUnit 5, Mockito, Testcontainers(Oracle `gvenzl/oracle-free:23-slim`, Redis, Elasticsearch, pgvector, Kafka) | Boot 4에서는 `@MockBean` 대신 `@MockitoBean` |
| Build | Gradle 9 (Groovy DSL), Gradle Wrapper | |
| CI | GitHub Actions | build + test |
| AI | Spring AI 2.0.x + Anthropic Claude (`spring-ai-starter-model-anthropic`) | ebook 회원 앱의 도서 추천 챗봇. Boot 4.0~4.1 호환 라인(2.1.x는 Boot 4.2 기준). 도구 호출로 DB를 찾고, 답변은 SSE로 흘려 보냅니다(가상 스레드). 후보 검색은 키워드 검색과 벡터 검색을 합칩니다 |

## 3. 모듈과 패키지 구조 (두 서비스 공통)

Gradle 멀티모듈입니다. 모듈 이름의 `library`는 ebook 서비스에서 `ebook`으로 바뀝니다.

```
library-loan-service/
├── library-core/     일반 jar. 실행하지 않음
├── library-user/     회원 앱 (bootJar)  :8081
└── library-admin/    관리자 앱 (bootJar) :9081
```

의존 방향은 `user → core`, `admin → core` 뿐입니다. user와 admin은 서로 의존하지 않습니다.

```
library-core   com.ryu.library
├── global
│   ├── config             JpaConfig(Auditing), ClockConfig
│   ├── exception          ErrorCode, BusinessException, ErrorResponse, GlobalExceptionHandler(API 공통)
│   └── common             BaseTimeEntity, ApiResponse, PageResponse, CursorResponse
├── member
│   ├── domain             Member, MemberRole, MemberStatus
│   ├── repository         MemberRepository
│   └── service            두 앱이 함께 쓰는 도메인 규칙만 (예: 회원 정지 판단)
├── book ...
└── loan ...
resources/application-core.yml, db/migration/
testFixtures/              TestcontainersConfiguration (user, admin 테스트에서도 사용)

library-user   com.ryu.library
├── LibraryUserApplication  메인 클래스를 com.ryu.library에 두어 core까지 스캔
└── user
    ├── global             SecurityConfig, 화면용 예외 처리
    ├── loan
    │   ├── controller     LoanViewController(화면), LoanApiController(/api)
    │   ├── service        LoanService (@Transactional, 흐름 조립, Response DTO 변환)
    │   └── dto            LoanCreateRequest, LoanResponse
    └── ...

library-admin  com.ryu.library
├── LibraryAdminApplication
└── admin
    ├── global             SecurityConfig(ADMIN만 허용), 화면용 예외 처리
    ├── book               controller, service, dto (도서·소장 자료 관리)
    └── ...
```

## 4. 개발 규칙

DB 설계, 엔티티, 계층, 예외, 트랜잭션, 테스트, Git 등 두 서비스 공통 규칙은 `01-rules.md`를 따릅니다.

## 5. 인증 흐름 (두 서비스 공통, user와 admin 앱이 각각 가짐)

```
브라우저 (Thymeleaf)                        외부 클라이언트 / Swagger
    │ POST /login (폼)                            │ POST /api/v1/auth/login (JSON)
    ▼                                             ▼
 세션 생성, 세션 쿠키                        AccessToken(30분) + RefreshToken(7일) 발급
    │                                             │ Authorization: Bearer ...
    ▼                                             ▼
 formLoginFilterChain (/**)                   apiFilterChain (/api/**, stateless)
```

구현 순서: 세션 Form Login 먼저 → API용 JWT 추가 → FilterChain 분리 커밋.

### API 토큰 (user 앱)
- Access Token: JWT(HS256), 30분. `sub`에 회원 ID, `roles`에 권한만 넣습니다. 서명과 만료 검증은 Spring Security 리소스 서버(`oauth2ResourceServer().jwt()`)가 합니다.
- Refresh Token: 무작위 32바이트 문자열, 7일. DB(REFRESH_TOKEN)에는 SHA-256 해시만 저장합니다.
  - 갱신할 때마다 새 토큰으로 바꾸고 쓴 토큰은 폐기합니다(토큰 교체).
  - 폐기된 토큰이 다시 오면 탈취로 보고 그 회원의 토큰을 모두 폐기합니다.
- 로그아웃은 Refresh Token만 폐기합니다. 이미 발급된 Access Token은 만료될 때까지 유효합니다(짧은 만료 시간으로 위험을 줄임).
- 서명 키는 환경 변수 `LIBRARY_JWT_SECRET`(32바이트 이상)로만 넣습니다. 없거나 짧으면 앱이 시작되지 않습니다.
- 화면 세션 쿠키로는 API가 인증되지 않습니다. API 체인은 세션을 읽지 않습니다.

### 화면 세션 저장소 (Redis)
- 두 서비스의 user, admin 앱은 로그인 세션을 톰캣 메모리가 아니라 Redis에 둡니다(Spring Session). 앱을 재시작하거나 여러 대로 늘려도 로그인이 유지됩니다. 네 앱이 같은 Redis를 쓰고 키 앞부분(`ebook-user:session`, `library-admin:session` 등)과 쿠키 이름(`EBOOK_USER_SESSION`, `LIBRARY_USER_SESSION` 등)으로 나눕니다.
- 같은 Redis를 쓰므로 앱마다 키 이름 공간을 나눕니다: `ebook-user:session:*`, `ebook-admin:session:*`, `library-user:session:*`, `library-admin:session:*`.
- 쿠키 이름도 앱마다 다릅니다(`EBOOK_USER_SESSION`, `EBOOK_ADMIN_SESSION`, `LIBRARY_USER_SESSION`, `LIBRARY_ADMIN_SESSION`). 쿠키는 포트를 가리지 않아, 같은 호스트에 두 앱을 띄우면 같은 이름의 쿠키가 서로 덮어쓰기 때문입니다.
- 회원 앱은 한 계정이 한 곳에서만 로그인합니다. 새로 로그인하면 먼저 로그인한 세션이 만료되어 `/login?expired`로 갑니다.
  Spring Security의 기본 `SessionRegistry`는 그 서버의 메모리만 보므로, Redis의 색인(회원 아이디 → 세션)을 보는 `SpringSessionBackedSessionRegistry`를 씁니다(`repository-type: indexed`).
- 세션에는 엔티티가 아니라 `LoginMember`(ID, 아이디, 이름, 권한)만 들어갑니다. JDK 직렬화로 저장하므로 이 클래스의 필드를 바꾸면 이전 세션은 읽지 못해 다시 로그인해야 합니다.
- Redis 주소는 `REDIS_HOST`, `REDIS_PORT` 환경 변수로 넣습니다(기본 localhost:6379). 로컬은 `docker compose up -d`가 Oracle과 함께 띄웁니다.

### 캐시 (ebook 회원 앱: Redis)
- 대상은 모든 방문자가 같은 결과를 보고 자주 읽는 조회입니다: 메인 화면의 베스트셀러와 신간(1분), 분류 목록(10분). 회원마다 다른 데이터(장바구니, 주문)는 캐시하지 않습니다.
- 방식은 cache-aside입니다(`@Cacheable`). 캐시에 있으면 돌려주고, 없으면 DB에서 읽어 넣습니다.
- 값은 JSON으로 저장합니다. JSON에 타입 정보를 넣는 방식은 record(final 클래스)에서 타입이 붙지 않아 읽을 때 Map으로 돌아오므로, 캐시마다 값의 타입을 직렬화기에 직접 알려 줍니다(`CacheConfig`).
- `@Cacheable`은 프록시로 동작해 같은 클래스 안의 호출에는 적용되지 않습니다. 그래서 캐시 메서드를 별도 빈(`HomeCatalogService`, `CategoryCacheService`)에 둡니다.
- 무효화: 관리자 앱이 전자책을 등록하거나 가격, 판매 상태를 바꾸면 메인 화면 캐시 키를 지웁니다(`CatalogCacheEvictor`). 캐시가 Redis에 있어서 다른 앱이 지울 수 있습니다. 지우는 시점은 트랜잭션 커밋 뒤입니다. 커밋 전에 지우면 그 사이의 조회가 바뀌기 전 데이터를 다시 캐시에 넣을 수 있습니다.
- 판매 수 변화(주문, 환불)로는 지우지 않습니다. 순위가 최대 1분 늦게 반영됩니다.
- 캐시 조회나 삭제가 Redis 오류로 실패하면 로그만 남기고 DB 조회로 넘어갑니다.
- 키 이름은 두 앱이 함께 쓰므로 core의 `CatalogCacheNames`에 둡니다(`ebook:cache:{이름}:all`).
- 도서관 인기 도서 추천은 아직 서버 메모리에 캐시합니다(실패 시 마지막 성공 결과로 대신하는 동작 때문).

### 전자책 검색 (ebook 서비스: Elasticsearch)
- 검색어가 있는 회원용 전자책 검색과 챗봇의 추천 후보 검색에 씁니다. 그 전에는 `lower(title) like '%검색어%'`라 인덱스를 타지 못했고, "자바"로 "자바의 정석"은 찾아도 낱말 순서가 다르거나 조사가 붙으면 찾지 못했습니다.
- **검색 엔진은 ID만 찾고 내용은 DB에서 읽습니다.** 색인에는 검색에 필요한 필드(제목, 저자, 출판사, 소개, 분류, 상태)만 넣습니다. 가격과 판매 수는 주문·환불 때마다 바뀌어, 색인에 두면 그때마다 다시 색인해야 합니다. DB가 기준이라 색인이 조금 늦어도 화면에 틀린 가격이 나오지 않습니다.
  - 관련도순: 페이지 나누기까지 검색 엔진이 하고, 그 페이지의 ID를 DB에서 읽어 같은 순서로 놓습니다.
  - 인기순·가격순 등: 검색 엔진에서 일치하는 ID(최대 1000개)만 받고 정렬과 페이지 나누기는 DB가 합니다.
- 한글은 Nori 형태소 분석기로 나눕니다(`docker/elasticsearch/Dockerfile`에서 플러그인 설치). 조사를 떼어 "자바의" → "자바"로 색인합니다. 설정과 매핑은 `ebook-core`의 `search/ebook-index.json`에 있고, 매핑은 `dynamic: strict`입니다.
- 쿼리: `multi_match`(cross_fields, 제목^3·저자^2·출판사)를 `must`에, 상태와 분류를 점수와 무관한 `filter`에 둡니다. 목록 검색은 모든 낱말이 들어 있어야 하고, 챗봇 후보 검색은 소개 글까지 보며 하나만 맞아도 됩니다.
- 색인 갱신: 관리자 앱이 전자책을 등록·수정·상태 변경하면 **커밋 뒤에** 색인합니다. 색인이 실패해도 DB 작업은 되돌리지 않습니다. 관리자 앱은 시작할 때 색인이 없으면 만들어 전체를 색인하고, 전자책 관리 화면의 "검색 색인 다시 만들기"로 언제든 DB와 맞출 수 있습니다.
- 장애 대비: 검색 엔진을 쓸 수 없으면(연결 1초, 응답 3초 제한) DB의 LIKE 검색으로 넘어갑니다. `ebook.search.enabled=false`(환경 변수 `EBOOK_SEARCH_ENABLED`)로 아예 끌 수도 있습니다.
- 서비스는 `EbookSearchClient` 인터페이스만 압니다. Spring Data Elasticsearch(Repository) 없이 공식 Java 클라이언트를 직접 써서 색인 설정과 쿼리를 그대로 다룹니다.
- 관리자 화면의 전자책 검색은 그대로 DB를 씁니다(모든 상태를 정확히 찾아야 하고 방금 등록한 책이 바로 보여야 함).

### 도서 검색 (도서관 서비스: Elasticsearch)
- 회원용 도서 검색(`/books`, `/api/v1/books`)도 같은 원칙으로 바꿨습니다. 검색어가 있으면 검색 엔진이 ID를 관련도순으로 찾고, 도서 내용과 소장 권수·대출 가능 여부는 DB에서 읽습니다. 소장 현황은 대출·반납 때마다 바뀌어 색인에 두지 않습니다.
- 같은 Elasticsearch를 쓰고 색인 이름으로 나눕니다(`library-book`). 두 서비스는 독립된 프로젝트라 검색 코드는 각자 가집니다(`library-core`의 `book.search`).
- 검색 대상은 제목^3, 저자^2, 출판사입니다. 그 전에는 제목과 저자만 `LIKE`로 찾았습니다.
- 색인 갱신은 단순하게 둡니다. 관리자 앱이 도서를 등록·수정하면 커밋 뒤에 바로 색인하고, 실패하면 로그만 남깁니다. ebook 서비스처럼 아웃박스와 Kafka로 재시도하지 않으므로, 어긋나면 도서 관리 화면의 "검색 색인 다시 만들기"로 맞춥니다.
- 검색 엔진을 쓸 수 없으면 DB의 LIKE 검색으로 넘어갑니다. `LIBRARY_SEARCH_ENABLED=false`로 끌 수 있습니다.
- 관리자 화면의 도서 검색은 그대로 DB를 씁니다.

### 챗봇 의미 검색, RAG (ebook 서비스: pgvector + Ollama)
- 챗봇은 추천할 책을 모델의 기억이 아니라 검색 도구(`searchEbooks`)로 우리 데이터에서 찾습니다. 키워드 검색만으로는 "퇴사하고 싶을 때 읽을 책"처럼 낱말이 겹치지 않는 질문에 후보가 나오지 않아, 뜻이 가까운 책을 찾는 의미 검색을 더했습니다.
- **하이브리드 검색**: 키워드 검색(Elasticsearch)과 의미 검색(pgvector)을 둘 다 하고, 결과를 한 개씩 번갈아 놓습니다. 제목이나 저자를 정확히 말한 질문은 키워드 쪽이, 상황을 설명한 질문은 의미 쪽이 잡습니다. 한쪽이 죽으면 남은 쪽으로 답하고, 둘 다 쓸 수 없으면 DB의 LIKE 검색으로 넘어갑니다.
- **저장소 분리**: 주문·회원 같은 서비스 데이터는 Oracle에 그대로 두고, PostgreSQL에는 전자책 임베딩만 둡니다(`ebook_vector` 테이블). 벡터 저장소는 DB를 따라가는 사본이라 언제든 지우고 다시 만들 수 있습니다.
  - PostgreSQL 연결 풀은 `DataSource` 빈으로 등록하지 않고 감싸서 둡니다. `DataSource` 빈이 하나 더 생기면 Spring Boot가 Oracle용 `DataSource`를 자동으로 만들지 않기 때문입니다.
  - 벡터 저장소에는 처음 쓸 때 연결합니다. 앱이 뜰 때 연결하면 PostgreSQL이 죽어 있을 때 앱 전체가 뜨지 못합니다.
- **임베딩**: Ollama의 `bge-m3`(1024차원, 한국어 지원, API 키 불필요). 채팅 모델은 Anthropic, 임베딩 모델은 Ollama라 `spring.ai.model.chat`과 `spring.ai.model.embedding`으로 어느 쪽을 쓸지 정해 둡니다. 정하지 않으면 `ChatModel` 빈이 둘이 되어 `ChatClient`를 만들 때 모호해집니다.
- **문서**: 전자책 한 권이 문서 하나입니다(제목, 저자, 출판사, 소개를 합친 글). 소개가 길어야 4,000자라 조각으로 나누지 않습니다. 문서 ID는 전자책 ID로 만든 고정 UUID라 다시 색인하면 덮어씁니다. 메타데이터에는 전자책 ID와 판매 상태를 넣고, 검색할 때 판매 중인 책만 거릅니다.
- **필터**: 메타데이터 조건은 문자열을 이어 붙이지 않고 `FilterExpressionBuilder`로 만듭니다.
- **색인 갱신**: 관리자 앱이 전자책을 등록·수정·상태 변경하면 커밋 뒤에 임베딩합니다. 임베딩은 외부 모델 호출이라 트랜잭션 안에서 하지 않습니다(모델이 느리면 DB 커넥션을 오래 붙잡음). 실패해도 DB 작업은 되돌리지 않고, 전자책 관리 화면의 "챗봇 추천용 임베딩 다시 만들기"로 맞춥니다.
- **가져온 ID는 DB에서 다시 읽습니다.** 키워드 검색과 같은 원칙입니다. 그 사이 숨겨진 책은 빠지고 가격은 항상 최신입니다.
- 테스트는 실제 pgvector 컨테이너를 쓰고, 임베딩 모델만 결과가 고정된 대역(`KeywordEmbeddingModel`)으로 바꿉니다. 대역은 뜻을 이해하지 못하므로 "의미가 가까운 책이 실제로 나오는지"는 Ollama를 띄운 로컬에서 확인합니다.
- `ebook.vector.enabled=false`(환경 변수 `EBOOK_VECTOR_ENABLED`)로 끌 수 있습니다.

### 상태 확인과 지표 (ebook 서비스: Actuator + Micrometer)
- `/actuator/health`: 로그인 없이 볼 수 있고 UP/DOWN만 나갑니다. 어떤 구성 요소가 죽었는지는 관리자에게만 보여 줍니다.
  - `/actuator/health/liveness`(프로세스가 살아 있는가)와 `/actuator/health/readiness`(요청을 받을 준비가 됐는가)를 나눕니다.
  - readiness에는 없으면 서비스가 안 되는 DB와 Redis(세션)만 넣었습니다. 검색 엔진은 죽어도 DB 검색으로 넘어가므로 상태에 넣지 않습니다.
- `/actuator/metrics`, `/actuator/prometheus`: 내부 정보라 ADMIN만 볼 수 있습니다. 지표마다 `application` 태그(앱 이름)가 붙습니다.
  Prometheus가 읽어 가게 하려면 관리 포트를 따로 열거나 수집용 인증을 붙여야 합니다. 수집 서버(Prometheus, Grafana)는 아직 두지 않았습니다.
- 업무 지표는 `ShopMetrics` 한곳에서 기록합니다.

| 지표 | 종류 | 태그 | 의미 |
|---|---|---|---|
| `ebook.order.created` | Counter | method, coupon | 만들어진 주문 수 |
| `ebook.payment` | Counter | method, outcome | 결제 승인·실패 수. 같은 지표라 실패율을 바로 계산할 수 있다 |
| `ebook.external.call` | Timer | method, outcome | 외부 호출(PG, AI 모델, 카카오페이) 소요 시간. `@LogExecutionTime` Aspect가 로그와 함께 기록 |
| `ebook.search.fallback` | Counter | engine | 검색 엔진·벡터 저장소를 못 써서 다른 방법으로 넘어간 횟수 |
| `ebook.outbox.pending` | Gauge | | 아직 Kafka로 보내지 못한 이벤트 수(관리자 앱). 쌓이면 Kafka에 붙지 못하는 것 |

- 태그에는 값의 가짓수가 정해진 것만 씁니다(결제 수단, 성공 여부, 메서드 이름). 주문번호나 회원 ID처럼 끝없이 늘어나는 값을 태그로 쓰면 조합마다 시계열이 하나씩 생겨 지표 저장소가 감당하지 못합니다.
- 분산 추적(Zipkin)은 넣지 않았습니다.

#### 도서관 서비스
- 같은 규칙으로 엔드포인트를 엽니다(상태는 누구나, 지표는 ADMIN). readiness에는 DB와 Redis(세션)를 넣었습니다.
- 업무 지표는 `LibraryMetrics` 한곳에서 기록합니다.

| 지표 | 종류 | 태그 | 의미 |
|---|---|---|---|
| `library.loan.created` | Counter | reserved | 대출 수. 예약해 둔 권을 수령한 대출인지 구분 |
| `library.loan.returned` | Counter | overdue | 반납 수. 연체 반납 비율을 바로 계산할 수 있다 |
| `library.reservation.created` | Counter | | 예약 수 |
| `library.search.fallback` | Counter | | 검색 엔진을 못 써서 DB 검색으로 넘어간 횟수 |

### 이벤트: 아웃박스와 Kafka (ebook 서비스)
- 대상은 "전자책이 등록되거나 바뀌면 검색 색인과 임베딩을 갱신한다"입니다. 그 전에는 커밋 직후에 이 요청 안에서 바로 색인했고, 실패하면 로그만 남기고 잃어버렸습니다.
  ```
  [관리자 앱] 전자책 저장 + OUTBOX_EVENT 저장 (한 트랜잭션)
      → 발행기(OutboxRelay, 1초마다): 발행 대기 이벤트를 순서대로 Kafka로 전송, 받았다는 답을 확인한 뒤 발행 완료로 표시
      → 토픽 ebook-event (키 = 전자책 ID, 파티션 3)
      → 컨슈머 그룹 ebook-search-indexer: Elasticsearch 색인
      → 컨슈머 그룹 ebook-vector-indexer: 임베딩 저장
      → 계속 실패하면 재시도(1초 간격 3번) 후 ebook-event.DLT
  ```
- **왜 아웃박스인가(이중 쓰기)**: DB 저장과 Kafka 전송을 따로 하면 둘 중 하나만 성공할 수 있습니다. 이벤트를 전자책과 같은 트랜잭션으로 DB에 저장해 두면, 전자책이 바뀌었으면 이벤트도 반드시 남고 롤백되면 함께 사라집니다. `OutboxPublisher`의 전파 옵션을 `MANDATORY`로 둬서 트랜잭션 없이 부르면 예외가 납니다.
- **전달 보장은 "최소 한 번"입니다.** 발행기가 보낸 뒤 완료 표시 전에 죽으면 같은 이벤트를 한 번 더 보냅니다. 그래서 컨슈머가 멱등이어야 합니다. 이벤트에는 전자책 ID만 싣고 컨슈머가 DB에서 지금 값을 읽어 같은 ID로 덮어쓰므로, 두 번 받아도 늦게 받아도 결과가 같습니다. 처리한 이벤트 ID를 따로 기록하지 않아도 되는 이유입니다.
- **순서**: 메시지 키가 전자책 ID라 같은 전자책의 이벤트는 같은 파티션에 순서대로 들어갑니다. 발행기는 하나가 실패하면 뒤의 이벤트를 보내지 않고 멈춥니다.
- **컨슈머 그룹을 나눈 이유**: 그룹마다 읽은 위치를 따로 기억합니다. 임베딩 모델(Ollama)이 죽어 임베딩 쪽이 밀리거나 DLT로 가도 검색 색인은 영향을 받지 않습니다.
- **실패 처리**: 리스너가 정상으로 끝나야 읽은 위치가 커밋됩니다(`ack-mode: record`). 실패하면 `DefaultErrorHandler`가 간격을 두고 다시 시도하고, 그래도 안 되면 `DeadLetterPublishingRecoverer`가 `ebook-event.DLT`로 보낸 뒤 다음 이벤트로 넘어갑니다. 실패한 이벤트 하나가 뒤를 영원히 막지 않으면서 버리지도 않습니다. DLT 토픽 이름은 코드에서 직접 정합니다(라이브러리 기본 이름은 버전마다 달라, 이 버전은 `-dlt`입니다).
- 프로듀서는 `acks=all`과 멱등 프로듀서(`enable.idempotence=true`)를 씁니다.
- 발행기와 컨슈머는 관리자 앱에서 돕니다(정기 작업은 관리자 앱 한 대라는 기존 가정). 발행기를 여러 대에서 돌리면 같은 이벤트를 함께 읽어 중복 전송이 늘어납니다(결과는 같음).
- **DLT 재처리**: 관리자 화면 "이벤트"(`/admin/events`)에서 발행 대기·발행 완료·DLT에 남은 건수를 보고, 원인을 고친 뒤 "실패한 이벤트 다시 보내기"로 DLT의 이벤트를 원래 토픽에 다시 보냅니다(`DeadLetterReplayer`). 자동으로 돌리지 않는 것은 원인이 그대로면 "실패 → DLT → 다시 보냄"이 끝없이 되풀이되기 때문입니다. 실행할 때만 전용 컨슈머 그룹(`ebook-dlt-replayer`)으로 읽고, 시작 시점의 끝 위치까지만 보내며, 보내는 데 성공한 데까지만 읽은 위치를 커밋합니다. 다시 보낸 이벤트는 두 그룹이 모두 받지만 색인이 멱등이라 결과는 같습니다.
- **아웃박스 정리**: 발행을 마친 지 7일(`ebook.event.outbox-retention`)이 지난 행을 매일 새벽 3시 30분에 지웁니다(`OutboxCleaner`). 발행 대기 행은 오래됐어도 지우지 않습니다.
- `ebook.event.enabled=false`(환경 변수 `EBOOK_EVENT_ENABLED`)면 Kafka 없이 예전처럼 커밋 직후에 바로 색인합니다.

### 결제: 카카오페이 (ebook 서비스)
- 결제 수단은 테스트 결제(Mock PG)와 카카오페이 둘입니다. 카카오페이는 Secret key(`KAKAOPAY_SECRET_KEY`)가 있을 때만 주문서에 보입니다. 가맹점 코드는 카카오페이가 공개한 테스트용 `TC0ONETIME`이라 실제 돈이 나가지 않습니다.
- 흐름이 둘로 나뉩니다.
  ```
  [결제 화면] POST /orders/{no}/payment/kakaopay/ready
      → 카카오페이 준비 API (결제 고유번호 tid를 PAYMENT.PG_TID에 저장)
      → 회원을 카카오페이 결제 화면으로 보냄 → 회원이 승인
      → GET /orders/{no}/payment/kakaopay/approve?pg_token=...  (카카오페이가 브라우저를 돌려보냄)
      → 카카오페이 승인 API → 주문을 잠그고 결제 완료 반영
  ```
- 원칙은 테스트 결제와 같습니다. PG 호출은 트랜잭션 밖에서 하고, 반영할 때 주문 행을 잠가 승인이 두 번 반영되지 않게 합니다. 카카오페이는 승인했는데 DB에 반영하지 못하면(그 사이 주문 취소 등) 승인을 취소합니다(보상 작업).
- 돌아오는 요청은 카카오페이가 보내 주는 GET이라 CSRF 토큰이 없습니다. 로그인한 본인의 결제 대기 주문이고, 준비 때 저장한 tid와 카카오페이가 준 `pg_token`이 있어야 승인됩니다. 세션 쿠키가 `SameSite=Lax`라 이런 화면 이동에는 함께 전송됩니다.
- 카카오페이로 만든 주문은 테스트 결제로 승인할 수 없습니다(돈을 내지 않고 결제 완료가 되기 때문).
- 환불은 결제한 수단의 PG로 보냅니다. 카카오페이는 금액을 지정한 부분 취소를 지원해, 항목 하나를 환불하면 그 항목의 실제 결제액만 취소합니다.
- 쿠폰으로 전액 할인된 주문(0원)은 카카오페이를 거치지 않고 바로 결제 완료로 처리하고, 환불할 때도 PG를 부르지 않습니다.
- **재시도(`@Retryable`, Spring 7 내장)는 다시 보내도 안전할 때만 합니다.**
  - 연결하지 못한 경우: 요청이 닿지 않았으므로 간격을 늘려 가며 두 번 더 시도합니다(200ms, 400ms).
  - 응답 시간 초과, 5xx: 재시도하지 않습니다. 카카오페이가 이미 처리했을 수 있어, 승인이나 부분 취소를 다시 보내면 두 번 처리될 수 있습니다. "거절"로 기록하지도 않고 외부 서비스 오류로 알려, 주문을 결제 대기로 남깁니다.
  - 4xx: 다시 보내도 결과가 같아 재시도하지 않고, 카카오페이가 준 사유로 결제 실패를 기록합니다.
- HTTP 클라이언트는 HTTP/1.1로 고정했습니다. JDK 클라이언트의 기본값(HTTP/2)이 평문 HTTP 서버에 업그레이드를 시도하면서 같은 POST가 두 번 나가는 것을 테스트에서 확인했기 때문입니다.
- 알려진 한계: 승인 요청의 응답을 받지 못한 경우(시간 초과) 카카오페이에서는 승인됐는데 우리 쪽은 결제 대기로 남을 수 있습니다. 카카오페이의 주문 조회 API로 상태를 맞추는 작업은 아직 없습니다.

- user 앱과 admin 앱은 세션을 공유하지 않습니다. 관리자는 admin 앱에서 따로 로그인합니다.
- 계정은 같은 MEMBER 테이블을 쓰고, admin 앱은 ROLE이 ADMIN인 회원만 로그인을 허용합니다. 일반 회원 아이디는 "없는 계정"과 똑같이 거부합니다.
- 관리자 화면 로그인 URL은 `/admin/login`, 회원 화면은 `/login`입니다. 로그인 성공 처리와 실패 처리는 Spring Security 필터가 맡습니다.
- API 인증 실패는 로그인 화면으로 보내지 않고 `ApiResponse` JSON(401 `C006`, 403 `C007`)으로 응답합니다.

## 6. 서비스 간 통신 (ebook → library)

ebook 메인 화면의 "도서관에서 많이 빌린 책, 전자책으로"는 도서관 서비스의 공개 API를 호출해 만듭니다.

```
ebook-user ── GET /api/v1/books/popular?limit=20 ──▶ library-user
   │  (HTTP Interface + RestClient, 연결 1초 / 응답 2초 타임아웃)
   │  ISBN이 같은 판매 중인 전자책만 남기고 도서관 순위대로 최대 8권
   ▼
 결과를 5분 캐시 → 실패하면 마지막 성공 결과, 없으면 섹션을 숨김(fallback)
```

- 회원 계정은 서비스마다 따로라 개인별 추천이 아니라 "많이 빌린 책" 순위를 씁니다. 응답에는 회원 정보를 넣지 않습니다.
- 주소는 설정(`ebook.library-api.base-url`, 환경 변수 `LIBRARY_API_URL`)으로만 바꿉니다. Docker compose에서는 서비스 이름 `http://library-user:8081`이 주소입니다.
- 도서관 서비스가 느리거나 죽어도 ebook 메인은 뜹니다. 다른 서비스 장애가 내 서비스로 번지지 않게 하는 것이 목적입니다.
- 테스트는 WireMock으로 정상, 500, 응답 지연(타임아웃), 캐시를 재현합니다.
- API 응답 형식을 바꾸면 ebook의 `LibraryBookClient`도 함께 바꿔야 합니다. 서비스가 늘어나면 계약 테스트(Pact, Spring Cloud Contract)로 이 약속을 자동 검증하는 것이 다음 단계입니다.

