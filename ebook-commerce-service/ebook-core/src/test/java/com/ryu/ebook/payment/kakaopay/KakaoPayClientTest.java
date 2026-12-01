package com.ryu.ebook.payment.kakaopay;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.payment.gateway.PaymentGateway.PgResult;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

// 카카오페이를 WireMock으로 대신해 요청 형식, 정상 응답, 거절, 서버 오류, 지연, 연결 실패를 확인합니다. 실제 카카오페이는 부르지 않습니다.
class KakaoPayClientTest {

    @RegisterExtension
    static WireMockExtension kakaoPay = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private KakaoPayClient client;

    @BeforeEach
    void setUp() {
        client = client(kakaoPay.baseUrl(), "test-secret-key");
    }

    @Test
    @DisplayName("결제 준비는 Secret key와 주문 정보, 돌아올 주소를 보내고 결제 고유번호와 결제 화면 주소를 받는다")
    void ready_요청형식_응답() {
        // given
        kakaoPay.stubFor(post(urlPathEqualTo("/online/v1/payment/ready")).willReturn(okJson("""
                {"tid":"T1234567890","next_redirect_pc_url":"https://online-pay.kakao.com/mockup/pc","created_at":"2026-12-01T10:00:00"}
                """)));

        // when
        KakaoPayClient.ReadyResult result = client.ready("20261201-000001", 5L, "이펙티브 자바 외 1건", 2, 41400);

        // then
        assertThat(result.tid()).isEqualTo("T1234567890");
        assertThat(result.redirectUrl()).isEqualTo("https://online-pay.kakao.com/mockup/pc");
        kakaoPay.verify(postRequestedFor(urlPathEqualTo("/online/v1/payment/ready"))
                .withHeader("Authorization", equalTo("SECRET_KEY test-secret-key"))
                .withRequestBody(equalToJson("""
                        {"cid":"TC0ONETIME","partner_order_id":"20261201-000001","partner_user_id":"5",
                         "item_name":"이펙티브 자바 외 1건","quantity":2,"total_amount":41400,"tax_free_amount":0,
                         "approval_url":"http://shop.test/orders/20261201-000001/payment/kakaopay/approve",
                         "cancel_url":"http://shop.test/orders/20261201-000001/payment/kakaopay/cancel",
                         "fail_url":"http://shop.test/orders/20261201-000001/payment/kakaopay/fail"}
                        """)));
    }

    @Test
    @DisplayName("결제 준비를 카카오페이가 거절하면 카카오페이가 준 사유로 결제 실패를 알린다")
    void ready_거절_사유전달() {
        // given
        kakaoPay.stubFor(post(urlPathEqualTo("/online/v1/payment/ready")).willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"error_code\":-780,\"error_message\":\"결제 금액이 올바르지 않습니다.\"}")));

        // when, then
        assertThatThrownBy(() -> client.ready("NO-1", 5L, "책", 1, 0))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("결제 금액이 올바르지 않습니다.")
                .extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_FAILED);
    }

    @Test
    @DisplayName("승인은 준비 때 받은 결제 고유번호와 pg_token을 보내고, 성공하면 그 고유번호를 돌려준다")
    void approve_성공() {
        // given
        kakaoPay.stubFor(post(urlPathEqualTo("/online/v1/payment/approve")).willReturn(okJson("""
                {"aid":"A1","tid":"T1","cid":"TC0ONETIME","amount":{"total":9000},"approved_at":"2026-12-01T10:01:00"}
                """)));

        // when
        PgResult result = client.approve("T1", "NO-1", 5L, "pg-token-abc");

        // then
        assertThat(result.success()).isTrue();
        assertThat(result.tid()).isEqualTo("T1");
        kakaoPay.verify(postRequestedFor(urlPathEqualTo("/online/v1/payment/approve")).withRequestBody(equalToJson("""
                {"cid":"TC0ONETIME","tid":"T1","partner_order_id":"NO-1","partner_user_id":"5","pg_token":"pg-token-abc"}
                """)));
    }

    @Test
    @DisplayName("승인을 카카오페이가 거절하면(4xx) 실패 결과와 사유를 돌려주고, 사유 형식이 다르면 일반 문구를 쓴다")
    void approve_거절_실패결과() {
        // given
        kakaoPay.stubFor(post(urlPathEqualTo("/online/v1/payment/approve")).willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"error_code\":-703,\"error_message\":\"결제 한도를 초과했습니다.\"}")));

        // when
        PgResult rejected = client.approve("T1", "NO-1", 5L, "pg-token");

        // then
        assertThat(rejected.success()).isFalse();
        assertThat(rejected.failReason()).isEqualTo("결제 한도를 초과했습니다.");

        // given: 본문이 JSON이 아닌 거절
        kakaoPay.stubFor(post(urlPathEqualTo("/online/v1/payment/approve"))
                .willReturn(aResponse().withStatus(401).withBody("unauthorized")));

        // when, then
        assertThat(client.approve("T1", "NO-1", 5L, "pg-token").failReason())
                .isEqualTo("카카오페이에서 결제를 처리하지 못했습니다.");
    }

    @Test
    @DisplayName("부분 취소는 취소할 금액을 보낸다")
    void cancel_금액지정() {
        // given
        kakaoPay.stubFor(post(urlPathEqualTo("/online/v1/payment/cancel")).willReturn(okJson("{\"tid\":\"T1\",\"status\":\"PART_CANCEL_PAYMENT\"}")));

        // when
        PgResult result = client.cancel("T1", 8100);

        // then
        assertThat(result.success()).isTrue();
        kakaoPay.verify(postRequestedFor(urlPathEqualTo("/online/v1/payment/cancel")).withRequestBody(equalToJson("""
                {"cid":"TC0ONETIME","tid":"T1","cancel_amount":8100,"cancel_tax_free_amount":0}
                """)));
    }

    @Test
    @DisplayName("카카오페이가 5xx로 답하거나 응답이 늦으면 거절로 기록하지 않고 외부 서비스 오류로 알리며, 다시 보내지 않는다")
    void 서버오류_지연_외부서비스오류() {
        // given: 서버 오류
        kakaoPay.stubFor(post(urlPathEqualTo("/online/v1/payment/approve")).willReturn(aResponse().withStatus(500)));

        // when, then
        assertThatThrownBy(() -> client.approve("T1", "NO-1", 5L, "pg-token"))
                .extracting("errorCode").isEqualTo(ErrorCode.EXTERNAL_API_UNAVAILABLE);

        // given: 응답 제한 시간(1초)보다 늦은 응답
        kakaoPay.stubFor(post(urlPathEqualTo("/online/v1/payment/cancel"))
                .willReturn(okJson("{}").withFixedDelay(2500)));

        // when, then: 처리됐는지 알 수 없어 요청은 한 번만 나간다
        assertThatThrownBy(() -> client.cancel("T1", 9000))
                .extracting("errorCode").isEqualTo(ErrorCode.EXTERNAL_API_UNAVAILABLE);
        kakaoPay.verify(1, postRequestedFor(urlPathEqualTo("/online/v1/payment/cancel")));
    }

    @Test
    @DisplayName("연결하지 못하면 재시도 대상 예외를 던진다. 요청이 닿지 않았기 때문이다")
    void 연결실패_재시도대상예외() {
        // given: 아무도 듣지 않는 포트
        KakaoPayClient unreachable = client("http://localhost:1", "test-secret-key");

        // when, then
        assertThatThrownBy(() -> unreachable.cancel("T1", 9000)).isInstanceOf(KakaoPayConnectException.class);
    }

    @Test
    @DisplayName("Secret key가 없으면 카카오페이를 부르지 않고 설정되지 않았다고 알린다")
    void 키없음_호출안함() {
        // given
        KakaoPayClient notConfigured = client(kakaoPay.baseUrl(), "");

        // when, then
        assertThat(notConfigured.isConfigured()).isFalse();
        assertThatThrownBy(() -> notConfigured.ready("NO-1", 5L, "책", 1, 9000))
                .hasMessageContaining("카카오페이가 설정되지 않았습니다.");
        kakaoPay.verify(0, postRequestedFor(urlPathEqualTo("/online/v1/payment/ready")));
    }

    private static KakaoPayClient client(String baseUrl, String secretKey) {
        KakaoPayProperties properties = new KakaoPayProperties(secretKey, "TC0ONETIME", baseUrl, "http://shop.test",
                Duration.ofSeconds(2), Duration.ofSeconds(1));
        return new KakaoPayConfig().kakaoPayClient(RestClient.builder(), properties);
    }
}
