package com.ryu.ebook.user.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ryu.ebook.member.domain.Member;
import com.ryu.ebook.member.repository.MemberRepository;
import com.ryu.ebook.support.RedisTestcontainersConfiguration;
import com.ryu.ebook.support.TestcontainersConfiguration;
import jakarta.servlet.http.Cookie;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

// 화면 로그인 세션이 실제 Redis에 저장되는지, 한 계정이 한 곳에서만 로그인되는지 확인합니다.
@Import({TestcontainersConfiguration.class, RedisTestcontainersConfiguration.class})
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
class RedisSessionTest {

    private static final String COOKIE = "EBOOK_USER_SESSION";
    private static final String PASSWORD = "password1!";

    @Autowired MockMvc mockMvc;
    @Autowired MemberRepository memberRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired StringRedisTemplate redisTemplate;
    @Autowired JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        memberRepository.save(Member.create("session01", passwordEncoder.encode(PASSWORD), "세션회원", "session01@example.com"));
    }

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM MEMBER");
        Set<String> keys = redisTemplate.keys("ebook-user:session:*");
        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
    }

    @Test
    @DisplayName("로그인하면 세션이 Redis에 저장되고, 그 쿠키로 로그인이 필요한 화면에 들어갈 수 있다")
    void login_세션이Redis에저장() throws Exception {
        // when
        Cookie session = login();

        // then: 앱 전용 이름 공간 아래에 세션 키가 생긴다
        assertThat(redisTemplate.keys("ebook-user:session:sessions:*")).isNotEmpty();
        assertThat(redisTemplate.keys("ebook-admin:session:*")).isEmpty();
        mockMvc.perform(get("/coupons").cookie(session)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("세션 쿠키가 없거나 Redis에 없는 세션이면 로그인 화면으로 보낸다")
    void 세션없음_로그인화면() throws Exception {
        // when, then
        mockMvc.perform(get("/coupons")).andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/coupons").cookie(new Cookie(COOKIE, "bm8tc3VjaC1zZXNzaW9u")))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    @DisplayName("같은 계정으로 다른 곳에서 로그인하면 먼저 로그인한 세션은 만료되어 로그인 화면으로 간다")
    void login_두번째로그인_첫세션만료() throws Exception {
        // given
        Cookie first = login();

        // when
        Cookie second = login();

        // then
        assertThat(second.getValue()).isNotEqualTo(first.getValue());
        mockMvc.perform(get("/coupons").cookie(first)).andExpect(redirectedUrl("/login?expired"));
        mockMvc.perform(get("/coupons").cookie(second)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("로그아웃하면 Redis의 세션이 지워져 같은 쿠키로 다시 들어갈 수 없다")
    void logout_세션삭제() throws Exception {
        // given
        Cookie session = login();

        // when
        mockMvc.perform(post("/logout").cookie(session).with(csrf())).andExpect(redirectedUrl("/login?logout"));

        // then
        mockMvc.perform(get("/coupons").cookie(session)).andExpect(status().is3xxRedirection());
    }

    private Cookie login() throws Exception {
        Cookie cookie = mockMvc.perform(post("/login").with(csrf()).param("loginId", "session01").param("password", PASSWORD))
                .andExpect(redirectedUrl("/"))
                .andReturn().getResponse().getCookie(COOKIE);
        assertThat(cookie).isNotNull();
        return cookie;
    }
}
