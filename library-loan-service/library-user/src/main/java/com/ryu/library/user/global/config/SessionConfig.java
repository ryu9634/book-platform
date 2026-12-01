package com.ryu.library.user.global.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.security.SpringSessionBackedSessionRegistry;

/**
 * 한 계정의 로그인 세션 목록을 Redis에서 찾아 주는 SessionRegistry.
 * Spring Security의 기본 SessionRegistry는 그 서버의 메모리만 보므로, 앱이 여러 대면 다른 서버에서 한 로그인을 모릅니다.
 * Spring Session의 색인(회원 아이디 → 세션)을 쓰면 어느 서버에서 로그인했든 찾을 수 있습니다.
 */
@Configuration
public class SessionConfig<S extends Session> {

    @Bean
    public SessionRegistry sessionRegistry(FindByIndexNameSessionRepository<S> sessionRepository) {
        return new SpringSessionBackedSessionRegistry<>(sessionRepository);
    }
}
