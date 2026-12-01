package com.ryu.ebook.global.aop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ryu.ebook.global.metrics.ShopMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

// 스프링 컨텍스트 없이 프록시만 만들어 Aspect가 실제로 끼어드는지 확인합니다.
@ExtendWith(OutputCaptureExtension.class)
class ExecutionTimeAspectTest {

    private final Target target = proxy(new Target());

    @Test
    @DisplayName("어노테이션이 붙은 메서드는 반환값을 그대로 돌려주고 실행 시간을 INFO로 남긴다")
    void measure_정상_INFO로그(CapturedOutput output) {
        // when
        String result = target.fast("비밀 질문");

        // then
        assertThat(result).isEqualTo("ok");
        assertThat(output).contains("INFO").contains("execution. method=Target.fast(..)").contains("elapsedMs=");
    }

    @Test
    @DisplayName("기준 시간 이상 걸리면 WARN으로 남긴다")
    void measure_기준초과_WARN로그(CapturedOutput output) {
        // when
        target.slow();

        // then
        assertThat(output).contains("WARN").contains("slow execution. method=Target.slow()").contains("thresholdMs=0");
    }

    @Test
    @DisplayName("예외는 삼키지 않고 그대로 던지며, 메시지 대신 예외 종류만 남긴다")
    void measure_예외_그대로던짐(CapturedOutput output) {
        // when, then
        assertThatThrownBy(target::failing).isInstanceOf(IllegalStateException.class).hasMessage("내부 주소 10.0.0.1");
        assertThat(output).contains("execution failed. method=Target.failing()").contains("cause=IllegalStateException")
                .doesNotContain("10.0.0.1");
    }

    @Test
    @DisplayName("인자는 로그에 남기지 않는다")
    void measure_인자_로그에없음(CapturedOutput output) {
        // when
        target.fast("비밀 질문");

        // then
        assertThat(output).doesNotContain("비밀 질문");
    }

    @Test
    @DisplayName("어노테이션이 없는 메서드와 같은 클래스 안에서 부른 메서드에는 적용되지 않는다")
    void measure_어노테이션없음_내부호출_미적용(CapturedOutput output) {
        // when: callsFastInternally는 this.fast()를 부르므로 프록시를 거치지 않는다
        target.plain();
        target.callsFastInternally();

        // then
        assertThat(output).doesNotContain("execution.");
    }

    @Test
    @DisplayName("지표를 연결하면 실행 시간을 성공과 실패로 나눠 지표로도 남긴다")
    void measure_지표기록() {
        // given
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AspectJProxyFactory factory = new AspectJProxyFactory(new Target());
        factory.addAspect(new ExecutionTimeAspect(new ShopMetrics(registry)));
        Target measured = factory.getProxy();

        // when
        measured.fast("인자");
        assertThatThrownBy(measured::failing).isInstanceOf(IllegalStateException.class);

        // then
        assertThat(registry.get("ebook.external.call").tag("method", "Target.fast(..)").tag("outcome", "success")
                .timer().count()).isEqualTo(1);
        assertThat(registry.get("ebook.external.call").tag("method", "Target.failing()").tag("outcome", "failure")
                .timer().count()).isEqualTo(1);
    }

    private static Target proxy(Target target) {
        AspectJProxyFactory factory = new AspectJProxyFactory(target);
        factory.addAspect(new ExecutionTimeAspect());
        return factory.getProxy();
    }

    static class Target {

        @LogExecutionTime
        public String fast(String argument) {
            return "ok";
        }

        @LogExecutionTime(slowMillis = 0)
        public void slow() {
        }

        @LogExecutionTime
        public void failing() {
            throw new IllegalStateException("내부 주소 10.0.0.1");
        }

        public void plain() {
        }

        public String callsFastInternally() {
            return fast("내부 호출");
        }
    }
}
