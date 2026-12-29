# book-platform

[![CI](https://github.com/ryu9634/book-platform/actions/workflows/ci.yml/badge.svg)](https://github.com/ryu9634/book-platform/actions/workflows/ci.yml)

도서관 대출 시스템과 전자책 쇼핑몰, 두 서비스로 이루어진 **백엔드 중심 풀스택 개인 프로젝트**입니다.
기능 수를 늘리기보다 **실무에서 사고가 나기 쉬운 지점**을 다루는 데 집중했습니다.

- **동시 요청과 결제**: 대출·쿠폰·결제 요청이 동시에 몰려도 수량과 금액이 어긋나지 않게 락과 보상 처리를 적용했습니다.
- **이벤트 유실 방지**: DB 변경과 Kafka 발행이 어긋나지 않도록 트랜잭션 아웃박스와 DLT 재처리를 구현했습니다.
- **AI 도서 추천 챗봇**: RAG와 도구 호출로 실제 판매 중인 책을 추천하고, 유료 API 비용을 한도로 통제합니다.

| | |
|---|---|
| 구성 | 독립 서비스 2개 · 실행 앱 4개(회원/관리자) · Gradle 멀티모듈 모노레포 |
| 규모 | 테이블 29개 · 자바 클래스 390여 개 · 화면 템플릿 51개 · REST API(Swagger 문서화) |
| 테스트 | 테스트 메서드 519개. 단위 테스트와 실제 Oracle·Redis·Elasticsearch·Kafka·pgvector 컨테이너를 쓰는 통합 테스트를 PR마다 실행 |
| 주요 기술 | Java 21 · Spring Boot 4.1 · JPA · Oracle · Redis · Kafka · Elasticsearch · Spring AI · Thymeleaf |

**바로 가기**: [화면](#화면) · [핵심 구현](#핵심-구현) · [기술 스택](#기술-스택) · [테스트](#테스트) · [실행](#실행) · [설계 문서](#문서)

## 서비스

| 서비스 | 내용 | 회원 / 관리자 포트 |
|---|---|---|
| [도서 대출 관리](library-loan-service) | 도서 검색, 대출·반납·연장, 예약 대기열, 연체 정지. 관리자는 국립중앙도서관 API로 서지 정보를 불러와 도서 등록 | 8081 / 9081 |
| [ebook 커머스](ebook-commerce-service) | 전자책 검색, 장바구니, 선착순 쿠폰, 카카오페이 결제·부분 환불, 내 서재·뷰어, 리뷰, AI 도서 추천 챗봇. 관리자는 상품·주문·쿠폰·매출·이벤트·챗봇 운영 | 8082 / 9082 |

```mermaid
flowchart TB
    subgraph ebook[ebook 커머스]
        EU[ebook-user<br/>회원 화면 + API]
        EA[ebook-admin<br/>관리자 + 이벤트 발행·소비]
    end
    subgraph library[도서 대출 관리]
        LU[library-user<br/>회원 화면 + API]
        LA[library-admin<br/>관리자 + 스케줄러]
    end
    subgraph shared[두 서비스가 함께 쓰는 인프라]
        DB[(Oracle<br/>서비스별 스키마)]
        RD[(Redis<br/>세션 · 캐시)]
        ES[(Elasticsearch<br/>검색)]
    end
    subgraph only[ebook 전용 인프라]
        KF[[Kafka<br/>전자책 변경 이벤트]]
        PG[(pgvector + Ollama<br/>임베딩)]
    end
    subgraph ext[외부 API]
        AI[Anthropic Claude]
        KP[카카오페이]
        NL[국립중앙도서관]
    end
    EU -- 인기 도서 API --> LU
    ebook --> shared
    library --> shared
    ebook --> only
    EU -- 도서 추천 --> AI
    ebook -- 결제 · 환불 --> KP
    LA -- 서지 정보 --> NL
```

서비스마다 `core`(도메인) · `user`(회원 앱) · `admin`(관리자 앱) 모듈로 나누고, 의존은 `user → core`, `admin → core` 한 방향만 허용했습니다.

## 화면

<table>
  <tr>
    <td width="50%"><img src="docs/images/ebook-home.png" alt="ebook 메인"><br><sub><b>ebook 메인</b> — 베스트셀러와, 도서관 서비스의 인기 대출 API를 불러 만든 추천 영역</sub></td>
    <td width="50%"><img src="docs/images/library-books.png" alt="도서관 도서 검색"><br><sub><b>도서관 도서 검색</b> — 소장 권수와 대출 가능 여부</sub><br><br>
        <img src="docs/images/library-my-loans.png" alt="내 대출"><br><sub><b>내 대출</b> — 반납 예정일, 연장·반납</sub></td>
  </tr>
  <tr>
    <td><img src="docs/images/ebook-coupons.png" alt="쿠폰"><br><sub><b>쿠폰</b> — 선착순 쿠폰의 남은 수량과 내 쿠폰</sub></td>
    <td><img src="docs/images/ebook-checkout.png" alt="주문서"><br><sub><b>주문서</b> — 결제 수단과 쓸 수 있는 쿠폰 선택</sub></td>
  </tr>
  <tr>
    <td><img src="docs/images/ebook-payment-kakaopay.png" alt="카카오페이 결제"><br><sub><b>카카오페이 결제</b> — 쿠폰 할인을 반영한 금액으로 카카오페이 결제창 이동</sub></td>
    <td><img src="docs/images/ebook-chat.png" alt="AI 도서 추천"><br><sub><b>AI 도서 추천</b> — 질문 입력과 오늘 남은 사용량</sub></td>
  </tr>
  <tr>
    <td><img src="docs/images/ebook-admin-events.png" alt="관리자: 이벤트 처리 현황"><br><sub><b>관리자: 이벤트 처리 현황</b> — 검색 엔진과 임베딩 모델이 꺼진 동안 처리하지 못한 이벤트가 DLT에 보관된 상태. 복구한 뒤 다시 보낼 수 있음</sub></td>
    <td><img src="docs/images/ebook-admin-chat-prompt.png" alt="관리자: 챗봇 프롬프트 관리"><br><sub><b>관리자: 챗봇 프롬프트 관리</b> — 시스템 프롬프트를 재배포 없이 수정하고 변경 이력을 보관</sub></td>
  </tr>
</table>

## 핵심 구현

### 1. 동시 요청에도 어긋나지 않는 대출·쿠폰·결제

**문제**: 마지막 한 권, 선착순 쿠폰, 같은 주문의 결제에 요청이 동시에 들어오면 수량과 상태가 어긋납니다.

**해결**: 충돌 빈도와 실패했을 때의 피해를 기준으로 락을 골랐습니다.

| 상황 | 방식 | 검증 |
|---|---|---|
| 남은 한 권을 동시에 대출 | 충돌이 드물어 낙관적 락(`@Version`) | 2명이 동시에 요청하면 1명만 성공 — [`LoanConcurrencyTest`](library-loan-service/library-core/src/test/java/com/ryu/library/loan/service/LoanConcurrencyTest.java) |
| 선착순 쿠폰 발급 | 한 장도 더 나가면 안 되므로 비관적 락 + UNIQUE 제약 | 10장짜리 쿠폰에 30명이 동시에 요청하면 정확히 10장 발급 — [`CouponIssueConcurrencyTest`](ebook-commerce-service/ebook-user/src/test/java/com/ryu/ebook/user/coupon/service/CouponIssueConcurrencyTest.java) |
| 같은 주문에 결제 요청이 두 번 | 주문 행을 비관적 락으로 잠근 뒤 상태 확인 | 동시에 두 번 승인해도 한 번만 반영 — [`OrderPaymentScenarioTest`](ebook-commerce-service/ebook-core/src/test/java/com/ryu/ebook/order/service/OrderPaymentScenarioTest.java) |

### 2. 외부 호출을 트랜잭션 밖으로 분리한 결제·환불

**문제**: PG 호출을 트랜잭션 안에서 하면 응답을 기다리는 동안 DB 커넥션과 락을 붙잡습니다. 밖으로 빼면 PG는 승인했는데 주문에는 반영하지 못하는 경우가 생깁니다.

**해결**
- **PG 승인 → (트랜잭션) 주문 잠금·결제 반영·서재 지급** 순서로 나누고, 그 사이 주문이 취소되는 등 반영할 수 없으면 PG 승인을 취소합니다(보상 처리).
- 재시도는 **요청이 PG에 닿지 않은 연결 실패에만** 합니다. 응답 시간 초과나 5xx는 이미 처리됐을 수 있어 다시 보내지 않습니다.
- 쿠폰 할인액을 주문 항목마다 나눠 저장해, 항목 하나를 환불하면 그 항목의 실제 결제액만 부분 취소합니다.

**검증**: 승인 후 반영 실패 시 취소되는지 테스트하고, 승인 거절·5xx·응답 지연·연결 실패를 재현했습니다. — [`KakaoPayServiceTest`](ebook-commerce-service/ebook-core/src/test/java/com/ryu/ebook/payment/service/KakaoPayServiceTest.java) · [`KakaoPayClientTest`](ebook-commerce-service/ebook-core/src/test/java/com/ryu/ebook/payment/kakaopay/KakaoPayClientTest.java) · [`KakaoPayScenarioTest`](ebook-commerce-service/ebook-core/src/test/java/com/ryu/ebook/payment/service/KakaoPayScenarioTest.java)

**코드**: [`PaymentService`](ebook-commerce-service/ebook-core/src/main/java/com/ryu/ebook/payment/service/PaymentService.java) · [`KakaoPayService`](ebook-commerce-service/ebook-core/src/main/java/com/ryu/ebook/payment/service/KakaoPayService.java) · [`RefundService`](ebook-commerce-service/ebook-core/src/main/java/com/ryu/ebook/order/service/RefundService.java)

### 3. 트랜잭션 아웃박스와 Kafka로 막은 이벤트 유실

**문제**: 전자책을 수정하면 검색 색인과 임베딩도 갱신해야 합니다. 처음에는 커밋 직후 바로 호출해서, 검색 엔진이 죽어 있으면 그 변경을 잃어버렸습니다.

**해결**

```mermaid
flowchart LR
    A[전자책 변경 +<br/>아웃박스 저장<br/>한 트랜잭션] --> B[발행기<br/>1초마다]
    B --> K[[ebook-event]]
    K --> S[검색 색인<br/>컨슈머 그룹]
    K --> V[임베딩<br/>컨슈머 그룹]
    S & V -- 재시도 3번 실패 --> D[[ebook-event.DLT]]
    D -- 관리자가 재처리 --> K
```

- 이벤트를 전자책과 같은 트랜잭션으로 저장해, DB 변경과 이벤트가 함께 남거나 함께 롤백됩니다.
- 전달 보장은 "최소 한 번"입니다. 이벤트에는 ID만 싣고 컨슈머가 DB의 최신 값으로 덮어써서, 두 번 받아도 결과가 같습니다.
- 컨슈머 그룹을 나눠 임베딩 모델이 죽어도 검색 색인은 계속 갱신됩니다.

**검증**: 실제 Kafka 컨테이너에서 발행부터 소비, 재시도, DLT 이동까지 확인했습니다. — [`EbookEventFlowTest`](ebook-commerce-service/ebook-admin/src/test/java/com/ryu/ebook/admin/event/EbookEventFlowTest.java) · [`DeadLetterReplayerTest`](ebook-commerce-service/ebook-admin/src/test/java/com/ryu/ebook/admin/event/DeadLetterReplayerTest.java)

**코드**: [`OutboxPublisher`](ebook-commerce-service/ebook-core/src/main/java/com/ryu/ebook/outbox/service/OutboxPublisher.java) · [`OutboxRelay`](ebook-commerce-service/ebook-admin/src/main/java/com/ryu/ebook/admin/event/OutboxRelay.java) · [`EbookChangedConsumer`](ebook-commerce-service/ebook-admin/src/main/java/com/ryu/ebook/admin/event/EbookChangedConsumer.java) · [`DeadLetterReplayer`](ebook-commerce-service/ebook-admin/src/main/java/com/ryu/ebook/admin/event/DeadLetterReplayer.java)

### 4. AI 도서 추천 챗봇 (Spring AI + Claude + RAG)

| 문제 | 해결 |
|---|---|
| LLM이 없는 책을 지어냄 | 도구 호출(`@Tool`)로 우리 데이터를 검색하게 하고, 결과에 있는 판매 중인 책만 추천하도록 프롬프트로 제한 |
| "퇴사하고 싶을 때 읽을 책"처럼 낱말이 겹치지 않는 질문 | 키워드 검색(Elasticsearch)과 의미 검색(pgvector)을 합친 하이브리드 검색. 한쪽이 죽으면 남은 쪽으로, 둘 다 죽으면 DB 검색으로 대체 |
| 모델이 남의 정보를 조회할 수 있음 | 회원 번호를 도구 인자로 받지 않고 서버가 `ToolContext`로 주입 |
| 유료 API 비용 | 계정별·서비스 전체 일일 토큰 한도, 관리자 화면의 즉시 중단 스위치, 질문 길이·연타·검색 횟수 상한 |
| 긴 응답 대기 시간 | SSE 스트리밍(가상 스레드). 화면은 `fetch`로 읽고, 스크립트가 없어도 폼 전송으로 동작 |

**코드**: [`ChatService`](ebook-commerce-service/ebook-user/src/main/java/com/ryu/ebook/user/chat/service/ChatService.java) · [`EbookSearchTools`](ebook-commerce-service/ebook-user/src/main/java/com/ryu/ebook/user/chat/client/EbookSearchTools.java) · [`EbookQueryService`](ebook-commerce-service/ebook-user/src/main/java/com/ryu/ebook/user/ebook/service/EbookQueryService.java) · [`PgVectorEbookVectorClient`](ebook-commerce-service/ebook-core/src/main/java/com/ryu/ebook/ebook/vector/PgVectorEbookVectorClient.java) · [설계 설명](ebook-commerce-service/README.md#ai-도서-추천-챗봇)

### 그 밖의 구현

| 주제 | 내용 |
|---|---|
| 인증 | 화면은 세션 + CSRF, API는 무상태 JWT로 `SecurityFilterChain`을 분리. Refresh Token은 쓸 때마다 교체하고, 이미 쓴 토큰이 다시 오면 그 회원의 토큰을 모두 무효화 — [`AuthService`](ebook-commerce-service/ebook-user/src/main/java/com/ryu/ebook/user/auth/service/AuthService.java) |
| 세션·캐시 | 로그인 세션을 Redis에 두어 재시작하거나 서버를 늘려도 유지. 메인 화면 목록과 분류는 Redis에 캐시하고 관리자가 상품을 바꾸면 커밋 뒤에 삭제 |
| 검색 | Nori 형태소 분석으로 한글 검색. 검색 엔진은 ID만 찾고 가격 같은 내용은 DB에서 읽음. 장애 시 DB 검색으로 대체 |
| 조회 성능 | DTO Projection과 batch fetch로 N+1 제거, 리뷰 API는 커서 페이징으로 count 쿼리 제거, 관리자 주문 검색은 QueryDSL 동적 쿼리 |
| 서비스 간 통신 | 도서관 서비스가 죽어도 ebook 메인이 뜨도록 짧은 타임아웃 + 캐시 + fallback — [`LibraryRecommendationService`](ebook-commerce-service/ebook-user/src/main/java/com/ryu/ebook/user/library/service/LibraryRecommendationService.java) |
| 운영 | Actuator로 liveness와 readiness를 분리하고, Micrometer로 결제 실패율·외부 호출 시간·미발행 이벤트 수를 지표로 기록 |
| 화면 | Thymeleaf 레이아웃과 CSS로 회원·관리자 화면을 구성하고 모바일 폭에 대응. 챗봇 스트리밍은 라이브러리 없이 JavaScript로 구현 |

### 알고 있는 한계

- 카카오페이 승인 응답을 받지 못하면(시간 초과) PG는 승인, 주문은 결제 대기로 남을 수 있습니다. 주문 조회 API로 상태를 맞추는 작업이 다음 과제입니다.
- 아웃박스 발행기는 관리자 앱 한 대에서 도는 것을 전제로 합니다. 여러 대로 늘리면 중복 전송이 늘어납니다(결과는 같음).
- 지표를 노출하는 데까지 구현했고, 수집 서버(Prometheus, Grafana)는 두지 않았습니다.

## 기술 스택

| 구분 | 사용 기술 |
|---|---|
| Language / Framework | Java 21, Spring Boot 4.1 (MVC), Spring Security, Spring Data JPA, QueryDSL |
| Frontend | Thymeleaf, JavaScript, CSS |
| DB / Cache | Oracle 23 Free, Flyway, Redis 7 (Spring Session, Spring Cache) |
| 검색 / 메시징 | Elasticsearch 9 + Nori, Apache Kafka 4 (KRaft) |
| AI | Spring AI 2.0, Anthropic Claude, PostgreSQL 17 + pgvector, Ollama (`bge-m3`) |
| Test | JUnit 5, Mockito, Testcontainers, WireMock |
| Infra / 문서 | Docker Compose, GitHub Actions, Gradle 9, Actuator + Micrometer, springdoc-openapi (Swagger UI) |

기술을 고른 이유는 [`docs/00-architecture.md`](docs/00-architecture.md)에 정리했습니다.

## 테스트

| 대상 | 방식 |
|---|---|
| 도메인 규칙 | 순수 JUnit (스프링 없이) |
| 서비스 | Mockito 단위 테스트 |
| Repository · 마이그레이션 | Testcontainers로 실제 Oracle에서 실행 |
| 세션 · 검색 · 이벤트 | Testcontainers로 Redis, Elasticsearch, pgvector, Kafka를 띄워 실행 |
| 컨트롤러 | `@WebMvcTest` + 실제 보안 설정 (인증, CSRF, 검증) |
| 외부 API | WireMock으로 정상·오류·지연 재현 |
| 핵심 시나리오 | 대출-반납, 주문-결제-환불 통합 테스트 + 동시 요청 테스트 |

AI 모델과 임베딩 모델은 대역으로 바꿔, 테스트가 유료 API나 모델 서버에 의존하지 않습니다.

## 실행

JDK 21과 Docker가 필요합니다. 전체 실행은 앱 4개와 인프라 6개를 함께 띄우므로 메모리를 넉넉히 잡아 주세요.

```bash
cp .env.example .env                         # 비밀번호와 JWT 키를 직접 채웁니다
docker compose --profile app up -d --build   # 인프라 + 앱 4개
```

처음 실행하면 임베딩 모델(약 1.2GB)을 내려받습니다. 다 받기 전에는 챗봇이 키워드 검색만 씁니다.
`.env`의 외부 서비스 키는 비워 둬도 앱이 뜹니다.

| 키 | 비워 두면 |
|---|---|
| `EBOOK_ANTHROPIC_API_KEY` | 챗봇만 사용할 수 없음 |
| `KAKAOPAY_SECRET_KEY` | 테스트 결제(Mock PG)만 사용. 키를 넣어도 테스트 가맹점이라 실제 돈은 나가지 않음 |
| `NL_API_KEY` | 도서 등록 때 서지 정보를 직접 입력 |

| 앱 | 주소 |
|---|---|
| 도서 대출 회원 / 관리자 | http://localhost:8081 / http://localhost:9081 |
| ebook 회원 / 관리자 | http://localhost:8082 / http://localhost:9082 |
| API 문서 | http://localhost:8081/swagger-ui.html · http://localhost:8082/swagger-ui.html |

테스트는 Docker를 켜고 서비스 폴더에서 `./gradlew test`로 실행합니다. IDE 실행 방법은 각 서비스 README에 있습니다.

## 문서

| 문서 | 내용 |
|---|---|
| [`docs/00-architecture.md`](docs/00-architecture.md) | 컨테이너 구성, 기술 선택 이유, 인증·검색·이벤트·결제 설계 |
| [`docs/01-rules.md`](docs/01-rules.md) | 개발 규칙 (DB 설계, 계층, 예외, 트랜잭션, 테스트, Git) |
| [도서 대출 README](library-loan-service/README.md) · [ebook README](ebook-commerce-service/README.md) | 기능 목록, 모듈, 로컬 실행 방법 |
| 서비스별 `docs/` | ERD와 비즈니스 규칙, 화면 흐름과 API 목록 ([도서관](library-loan-service/docs) · [ebook](ebook-commerce-service/docs)) |
