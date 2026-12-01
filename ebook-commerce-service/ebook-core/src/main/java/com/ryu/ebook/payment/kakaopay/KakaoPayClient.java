package com.ryu.ebook.payment.kakaopay;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.ryu.ebook.global.aop.LogExecutionTime;
import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.payment.gateway.PaymentGateway.PgResult;
import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * 카카오페이 온라인 결제 API(단건 결제). 준비 → (회원이 카카오페이 화면에서 승인) → 승인 → 필요하면 취소.
 *
 * 재시도 기준: 다시 보내도 안전할 때만 재시도합니다.
 * - 연결하지 못한 경우(KakaoPayConnectException)는 요청이 닿지 않았으므로 간격을 늘려 가며 다시 시도합니다.
 * - 응답을 기다리다 시간이 초과된 경우는 재시도하지 않습니다. 카카오페이가 이미 처리했을 수 있어,
 *   승인이나 부분 취소를 다시 보내면 두 번 처리될 수 있기 때문입니다.
 * - 4xx(잘못된 요청, 한도 초과, 이미 처리됨)는 다시 보내도 결과가 같아 재시도하지 않습니다.
 * - 5xx도 재시도하지 않습니다. 요청이 닿았으므로 처리됐는지 알 수 없습니다.
 *
 * @Retryable은 프록시로 동작하므로 다른 빈이 이 빈의 메서드를 부를 때만 적용됩니다.
 */
@Slf4j
public class KakaoPayClient {

    private static final String READY = "/online/v1/payment/ready";
    private static final String APPROVE = "/online/v1/payment/approve";
    private static final String CANCEL = "/online/v1/payment/cancel";

    private final RestClient restClient;
    private final KakaoPayProperties properties;

    public KakaoPayClient(RestClient restClient, KakaoPayProperties properties) {
        this.restClient = restClient;
        this.properties = properties;
    }

    public boolean isConfigured() {
        return properties.isConfigured();
    }

    /**
     * 결제 준비. 카카오페이가 결제 고유번호(tid)와 회원을 보낼 결제 화면 주소를 돌려줍니다.
     * 승인, 취소, 실패 후 돌아올 주소는 주문번호로 만듭니다.
     */
    @LogExecutionTime(slowMillis = 3000)
    @Retryable(includes = KakaoPayConnectException.class, maxRetries = 2, delay = 200, multiplier = 2)
    public ReadyResult ready(String orderNo, Long memberId, String itemName, int quantity, long amount) {
        requireConfigured();
        String callback = properties.returnBaseUrl() + "/orders/" + orderNo + "/payment/kakaopay";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("cid", properties.cid());
        body.put("partner_order_id", orderNo);
        body.put("partner_user_id", String.valueOf(memberId));
        body.put("item_name", itemName);
        body.put("quantity", quantity);
        body.put("total_amount", amount);
        body.put("tax_free_amount", 0);
        body.put("approval_url", callback + "/approve");
        body.put("cancel_url", callback + "/cancel");
        body.put("fail_url", callback + "/fail");
        try {
            ReadyResponse response = post(READY, body, ReadyResponse.class);
            if (response == null || response.tid() == null || response.redirectPcUrl() == null) {
                throw new BusinessException(ErrorCode.EXTERNAL_API_UNAVAILABLE);
            }
            return new ReadyResult(response.tid(), response.redirectPcUrl());
        } catch (RestClientResponseException e) {
            log.warn("kakaopay ready rejected. orderNo={}, status={}", orderNo, e.getStatusCode().value());
            throwIfServerError(e);
            throw new BusinessException(ErrorCode.PAYMENT_FAILED, failReason(e));
        } catch (RestClientException e) {
            throw unavailable("ready", orderNo, e);
        }
    }

    // 결제 승인. pgToken은 회원이 카카오페이 화면에서 승인한 뒤 돌아올 때 붙어 오는 값입니다.
    @LogExecutionTime(slowMillis = 3000)
    @Retryable(includes = KakaoPayConnectException.class, maxRetries = 2, delay = 200, multiplier = 2)
    public PgResult approve(String tid, String orderNo, Long memberId, String pgToken) {
        requireConfigured();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("cid", properties.cid());
        body.put("tid", tid);
        body.put("partner_order_id", orderNo);
        body.put("partner_user_id", String.valueOf(memberId));
        body.put("pg_token", pgToken);
        try {
            post(APPROVE, body, Map.class);
            return PgResult.ok(tid);
        } catch (RestClientResponseException e) {
            // 카카오페이가 거절했습니다(한도 초과, 잔액 부족, 이미 승인됨 등). 결제 실패로 기록합니다.
            log.warn("kakaopay approve rejected. orderNo={}, status={}", orderNo, e.getStatusCode().value());
            throwIfServerError(e);
            return PgResult.fail(failReason(e));
        } catch (RestClientException e) {
            throw unavailable("approve", orderNo, e);
        }
    }

    // 결제 취소(환불). 금액을 지정해 일부만 취소할 수 있습니다.
    @LogExecutionTime(slowMillis = 3000)
    @Retryable(includes = KakaoPayConnectException.class, maxRetries = 2, delay = 200, multiplier = 2)
    public PgResult cancel(String tid, long amount) {
        requireConfigured();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("cid", properties.cid());
        body.put("tid", tid);
        body.put("cancel_amount", amount);
        body.put("cancel_tax_free_amount", 0);
        try {
            post(CANCEL, body, Map.class);
            return PgResult.ok(tid);
        } catch (RestClientResponseException e) {
            log.warn("kakaopay cancel rejected. status={}", e.getStatusCode().value());
            throwIfServerError(e);
            return PgResult.fail(failReason(e));
        } catch (RestClientException e) {
            throw unavailable("cancel", tid, e);
        }
    }

    private <T> T post(String path, Map<String, Object> body, Class<T> responseType) {
        return restClient.post().uri(path)
                .header("Authorization", "SECRET_KEY " + properties.secretKey())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(responseType);
    }

    // 5xx는 카카오페이 쪽 장애라 처리됐는지 알 수 없습니다. "거절"로 기록하지 않고 "외부 서비스 오류"로 알립니다.
    // 주문은 결제 대기로 남아, 회원이 잠시 뒤 다시 시도할 수 있습니다.
    private static void throwIfServerError(RestClientResponseException e) {
        if (e.getStatusCode().is5xxServerError()) {
            throw new BusinessException(ErrorCode.EXTERNAL_API_UNAVAILABLE);
        }
    }

    private void requireConfigured() {
        if (!properties.isConfigured()) {
            throw new BusinessException(ErrorCode.PAYMENT_FAILED, "카카오페이가 설정되지 않았습니다.");
        }
    }

    // 연결조차 못 했으면 재시도 대상 예외로, 그 밖의 통신 오류(응답 시간 초과 등)는 "외부 서비스 오류"로 바꿉니다.
    // 예외 메시지에는 주소가 들어갈 수 있어 로그에는 종류만 남깁니다.
    private RuntimeException unavailable(String operation, String key, RestClientException e) {
        Throwable cause = e instanceof ResourceAccessException ? e.getCause() : null;
        if (cause instanceof ConnectException || cause instanceof HttpConnectTimeoutException) {
            log.warn("kakaopay connect failed. operation={}, key={}, cause={}", operation, key, cause.getClass().getSimpleName());
            return new KakaoPayConnectException(e);
        }
        log.warn("kakaopay call failed. operation={}, key={}, cause={}", operation, key, e.getClass().getSimpleName());
        return new BusinessException(ErrorCode.EXTERNAL_API_UNAVAILABLE);
    }

    // 카카오페이 오류 응답의 사유를 회원에게 보여 줄 문장으로 씁니다. 형식이 다르면 일반 문구로 대신합니다.
    private static String failReason(RestClientResponseException e) {
        try {
            ErrorResponse error = e.getResponseBodyAs(ErrorResponse.class);
            if (error != null && error.errorMessage() != null && !error.errorMessage().isBlank()) {
                return error.errorMessage();
            }
        } catch (RuntimeException ignored) {
            // 본문이 JSON이 아니면 아래 일반 문구를 씁니다.
        }
        return "카카오페이에서 결제를 처리하지 못했습니다.";
    }

    public record ReadyResult(String tid, String redirectUrl) {
    }

    record ReadyResponse(String tid, @JsonProperty("next_redirect_pc_url") String redirectPcUrl) {
    }

    record ErrorResponse(@JsonProperty("error_code") Integer errorCode, @JsonProperty("error_message") String errorMessage) {
    }
}
