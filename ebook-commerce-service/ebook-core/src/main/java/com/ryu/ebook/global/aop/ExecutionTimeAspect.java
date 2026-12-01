package com.ryu.ebook.global.aop;

import com.ryu.ebook.global.metrics.ShopMetrics;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * {@link LogExecutionTime}이 붙은 메서드의 실행 시간을 잽니다.
 * 시간 측정 코드를 메서드마다 넣지 않고 한곳에 모으기 위해 AOP로 분리했습니다.
 * 인자와 반환값은 개인정보(질문 내용 등)가 들어 있을 수 있어 남기지 않고, 예외도 메시지 대신 종류만 남깁니다.
 */
@Slf4j
@Aspect
@Component
public class ExecutionTimeAspect {

    private final ShopMetrics metrics;

    @Autowired
    public ExecutionTimeAspect(ShopMetrics metrics) {
        this.metrics = metrics;
    }

    // 지표 없이 로그만 남깁니다(스프링 컨텍스트 없는 테스트용).
    public ExecutionTimeAspect() {
        this.metrics = null;
    }

    @Around("@annotation(logExecutionTime)")
    public Object measure(ProceedingJoinPoint joinPoint, LogExecutionTime logExecutionTime) throws Throwable {
        long startedAt = System.nanoTime();
        String failure = null;
        try {
            return joinPoint.proceed();
        } catch (Throwable e) {
            failure = e.getClass().getSimpleName();
            // 예외를 삼키지 않습니다. 호출한 쪽의 처리(트랜잭션 롤백, 오류 응답)가 그대로 동작해야 합니다.
            throw e;
        } finally {
            long elapsedNanos = System.nanoTime() - startedAt;
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
            String method = joinPoint.getSignature().toShortString();
            // 같은 측정값을 지표로도 남깁니다. 로그는 한 건씩 보기 좋고, 지표는 평균과 분포를 보기 좋습니다.
            if (metrics != null) {
                metrics.externalCall(method, failure == null, Duration.ofNanos(elapsedNanos));
            }
            if (failure != null) {
                log.warn("execution failed. method={}, elapsedMs={}, cause={}", method, elapsedMillis, failure);
            } else if (elapsedMillis >= logExecutionTime.slowMillis()) {
                log.warn("slow execution. method={}, elapsedMs={}, thresholdMs={}", method, elapsedMillis,
                        logExecutionTime.slowMillis());
            } else {
                log.info("execution. method={}, elapsedMs={}", method, elapsedMillis);
            }
        }
    }
}
