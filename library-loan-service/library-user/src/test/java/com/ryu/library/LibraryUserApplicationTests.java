package com.ryu.library;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ryu.library.support.RedisTestcontainersConfiguration;
import com.ryu.library.support.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@Import({TestcontainersConfiguration.class, RedisTestcontainersConfiguration.class})
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
class LibraryUserApplicationTests {

    @Autowired
    MockMvc mockMvc;

    @Test
    @DisplayName("회원용 화면과 API 애플리케이션 컨텍스트가 뜨고, 로그인 없이 API 문서를 볼 수 있다")
    void contextLoads() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("도서 대출 관리 API"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"));
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("상태 확인은 로그인 없이 UP으로 답하고, 지표는 관리자만 볼 수 있다")
    void 액추에이터_상태와지표() throws Exception {
        // 상태: 구성 요소별 내용은 숨기고 UP/DOWN만 내보낸다
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        // 준비 상태에는 DB와 Redis가 들어 있다(둘 다 테스트 컨테이너로 떠 있음)
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        // 지표: 비로그인은 로그인 화면으로, 일반 회원은 403, 관리자는 조회
        mockMvc.perform(get("/actuator/metrics")).andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/actuator/metrics").with(user("member").roles("USER"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/metrics/jvm.memory.used").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("jvm.memory.used"))
                .andExpect(jsonPath("$.availableTags[?(@.tag == 'application')].values[0]").value("library-user"));
    }
}
