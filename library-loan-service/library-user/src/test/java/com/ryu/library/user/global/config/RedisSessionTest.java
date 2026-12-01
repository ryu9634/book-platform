package com.ryu.library.user.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.ryu.library.member.domain.Member;
import com.ryu.library.member.repository.MemberRepository;
import com.ryu.library.support.RedisTestcontainersConfiguration;
import com.ryu.library.support.TestcontainersConfiguration;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/**
 * 화면 로그인 세션이 실제 Redis에 저장되는지, 한 계정이 한 곳에서만 로그인되는지 확인합니다.
 * 세션 쿠키는 서블릿 필터(Spring Session)가 응답에 쓰므로, 가짜 서블릿 환경(MockMvc)이 아니라
 * 실제 내장 서버를 띄우고 브라우저처럼 HTTP로 요청합니다.
 */
@Import({TestcontainersConfiguration.class, RedisTestcontainersConfiguration.class})
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RedisSessionTest {

    private static final String COOKIE = "LIBRARY_USER_SESSION";
    private static final String PASSWORD = "password1!";
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");

    // 리다이렉트를 따라가지 않아야 어디로 보내는지(Location) 확인할 수 있습니다.
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    @Value("${local.server.port}")
    int port;

    @Autowired MemberRepository memberRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired StringRedisTemplate redisTemplate;
    @Autowired JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        memberRepository.save(Member.create("session01", passwordEncoder.encode(PASSWORD), "세션회원", "session01@example.com", null));
    }

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM MEMBER");
        Set<String> keys = redisTemplate.keys("library-user:session:*");
        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
    }

    @Test
    @DisplayName("로그인하면 세션이 Redis에 저장되고, 그 쿠키로 로그인이 필요한 화면에 들어갈 수 있다")
    void login_세션이Redis에저장() throws Exception {
        // when
        String session = login();

        // then: 앱 전용 이름 공간 아래에 세션 키가 생긴다
        assertThat(redisTemplate.keys("library-user:session:sessions:*")).isNotEmpty();
        assertThat(redisTemplate.keys("library-admin:session:*")).isEmpty();
        assertThat(get("/loans/my", session).statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("세션 쿠키가 없거나 Redis에 없는 세션이면 로그인 화면으로 보낸다")
    void 세션없음_로그인화면() throws Exception {
        // when, then
        assertThat(location(get("/loans/my", null))).endsWith("/login");
        assertThat(location(get("/loans/my", "bm8tc3VjaC1zZXNzaW9u"))).endsWith("/login");
    }

    @Test
    @DisplayName("같은 계정으로 다른 곳에서 로그인하면 먼저 로그인한 세션은 만료되어 로그인 화면으로 간다")
    void login_두번째로그인_첫세션만료() throws Exception {
        // given
        String first = login();

        // when
        String second = login();

        // then
        assertThat(second).isNotEqualTo(first);
        assertThat(location(get("/loans/my", first))).endsWith("/login?expired");
        assertThat(get("/loans/my", second).statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("로그아웃하면 Redis의 세션이 지워져 같은 쿠키로 다시 들어갈 수 없다")
    void logout_세션삭제() throws Exception {
        // given: 로그인한 화면에서 로그아웃 폼의 CSRF 토큰을 읽는다
        String session = login();
        String csrf = csrfToken(get("/loans/my", session).body());

        // when
        HttpResponse<String> logout = post("/logout", session, "_csrf=" + encode(csrf));

        // then
        assertThat(location(logout)).endsWith("/login?logout");
        assertThat(location(get("/loans/my", session))).endsWith("/login");
    }

    // 브라우저와 같은 순서: 로그인 화면을 열어 세션 쿠키와 CSRF 토큰을 받고, 그것으로 로그인합니다.
    // 로그인에 성공하면 세션 ID가 바뀌므로(세션 고정 공격 방지) 새 쿠키를 돌려줍니다.
    private String login() throws IOException, InterruptedException {
        HttpResponse<String> page = get("/login", null);
        String anonymous = sessionCookie(page);
        HttpResponse<String> response = post("/login", anonymous,
                "loginId=session01&password=" + encode(PASSWORD) + "&_csrf=" + encode(csrfToken(page.body())));
        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(location(response)).doesNotContain("error").doesNotContain("expired");
        String authenticated = sessionCookie(response);
        assertThat(authenticated).as("로그인 응답의 세션 쿠키").isNotNull().isNotEqualTo(anonymous);
        return authenticated;
    }

    private HttpResponse<String> get(String path, String session) throws IOException, InterruptedException {
        return http.send(request(path, session).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String session, String form) throws IOException, InterruptedException {
        return http.send(request(path, session)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path, String session) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (session != null) {
            builder.header("Cookie", COOKIE + "=" + session);
        }
        return builder;
    }

    private static String sessionCookie(HttpResponse<String> response) {
        return response.headers().allValues("Set-Cookie").stream()
                .filter(cookie -> cookie.startsWith(COOKIE + "="))
                .map(cookie -> cookie.substring(COOKIE.length() + 1).split(";", 2)[0])
                .filter(value -> !value.isEmpty())
                .findFirst().orElse(null);
    }

    private static String location(HttpResponse<String> response) {
        return response.headers().firstValue("Location").orElse("");
    }

    private static String csrfToken(String html) {
        Matcher matcher = CSRF.matcher(html);
        assertThat(matcher.find()).as("화면에 CSRF 토큰이 있어야 합니다").isTrue();
        return matcher.group(1);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
