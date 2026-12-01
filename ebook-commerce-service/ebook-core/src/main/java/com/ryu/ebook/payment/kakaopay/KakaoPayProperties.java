package com.ryu.ebook.payment.kakaopay;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 카카오페이 온라인 결제 설정.
 *
 * @param secretKey     카카오페이 개발자센터에서 받은 Secret key. 환경 변수로만 넣습니다. 비어 있으면 카카오페이 결제를 쓰지 않습니다.
 * @param cid           가맹점 코드. TC0ONETIME은 누구나 쓸 수 있는 테스트용 단건 결제 코드로, 실제 돈이 나가지 않습니다.
 * @param baseUrl       카카오페이 API 주소
 * @param returnBaseUrl 결제 화면에서 돌아올 우리 회원 앱의 주소(브라우저에서 보이는 주소)
 */
@ConfigurationProperties(prefix = "ebook.kakaopay")
public record KakaoPayProperties(
        String secretKey,
        @DefaultValue("TC0ONETIME") String cid,
        @DefaultValue("https://open-api.kakaopay.com") String baseUrl,
        @DefaultValue("http://localhost:8082") String returnBaseUrl,
        @DefaultValue("3s") Duration connectTimeout,
        @DefaultValue("10s") Duration readTimeout) {

    public boolean isConfigured() {
        return secretKey != null && !secretKey.isBlank();
    }
}
