package com.ryu.ebook.global.aop;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 메서드 실행 시간을 로그로 남깁니다. PG, AI 모델처럼 응답 시간이 우리 손 밖에 있는 외부 호출에 붙입니다.
 * 프록시로 동작하므로 스프링 빈의 public 메서드를 다른 빈이 호출할 때만 적용됩니다(같은 클래스 안의 호출, private 메서드는 제외).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface LogExecutionTime {

    // 이 시간(밀리초) 이상 걸리면 WARN으로 남깁니다.
    long slowMillis() default 1000;
}
