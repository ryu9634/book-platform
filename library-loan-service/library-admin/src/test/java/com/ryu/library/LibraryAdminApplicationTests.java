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
class LibraryAdminApplicationTests {

    @Autowired
    MockMvc mockMvc;

    @Test
    @DisplayName("관리자용 화면과 API 애플리케이션 컨텍스트가 뜬다")
    void contextLoads() {
    }

    @Test
    @DisplayName("상태 확인은 로그인 없이 UP으로 답하고, 지표는 관리자만 볼 수 있다")
    void 액추에이터_상태와지표() throws Exception {
        // 상태
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        // 지표: 비로그인은 로그인 화면으로, 관리자는 조회
        mockMvc.perform(get("/actuator/prometheus")).andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/actuator/metrics/jvm.memory.used").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableTags[?(@.tag == 'application')].values[0]").value("library-admin"));
    }
}
