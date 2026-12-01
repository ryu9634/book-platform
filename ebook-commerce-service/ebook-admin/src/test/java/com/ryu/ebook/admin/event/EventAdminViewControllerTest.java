package com.ryu.ebook.admin.event;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ryu.ebook.admin.support.AdminWebSecurityTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(EventAdminViewController.class)
@AdminWebSecurityTest
class EventAdminViewControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    EventAdminService eventAdminService;

    @Test
    @DisplayName("DLT에 이벤트가 쌓여 있으면 건수와 다시 보내기 버튼을 보여 준다")
    void status_실패이벤트있음() throws Exception {
        // given
        given(eventAdminService.status()).willReturn(new EventStatusResponse(true, 2, 30, 4L));

        // when, then
        mockMvc.perform(get("/admin/events").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("처리 실패 (DLT)")))
                .andExpect(content().string(containsString("실패한 이벤트 다시 보내기")));
    }

    @Test
    @DisplayName("실패한 이벤트가 없으면 다시 보내기 버튼이 없다")
    void status_실패이벤트없음() throws Exception {
        // given
        given(eventAdminService.status()).willReturn(new EventStatusResponse(true, 0, 30, 0L));

        // when, then
        mockMvc.perform(get("/admin/events").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("실패한 이벤트 다시 보내기"))));
    }

    @Test
    @DisplayName("Kafka에 붙지 못하면 건수를 알 수 없다고 알리고, 이벤트를 끈 환경이면 쓰지 않는 설정이라고 알린다")
    void status_Kafka장애_이벤트끔() throws Exception {
        // given
        given(eventAdminService.status()).willReturn(new EventStatusResponse(true, 9, 30, null),
                new EventStatusResponse(false, 0, 0, null));

        // when, then
        mockMvc.perform(get("/admin/events").with(user("admin").roles("ADMIN")))
                .andExpect(content().string(containsString("Kafka에 연결하지 못해")));
        mockMvc.perform(get("/admin/events").with(user("admin").roles("ADMIN")))
                .andExpect(content().string(containsString("이벤트를 쓰지 않는 설정입니다")))
                .andExpect(content().string(not(containsString("처리 실패 (DLT)"))));
    }

    @Test
    @DisplayName("다시 보내면 건수를 알리고, Kafka에 붙지 못하면 오류를 알린다")
    void replay_결과알림() throws Exception {
        // given
        given(eventAdminService.replayDeadLetters()).willReturn(4)
                .willThrow(new DeadLetterReplayException("실패", new RuntimeException("timeout")));

        // when, then
        mockMvc.perform(post("/admin/events/dead-letters/replay").with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(redirectedUrl("/admin/events"))
                .andExpect(flash().attribute("message", "실패한 이벤트를 다시 보냈습니다. (4건)"));
        mockMvc.perform(post("/admin/events/dead-letters/replay").with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(redirectedUrl("/admin/events"))
                .andExpect(flash().attributeExists("errorMessage"));
    }

    @Test
    @DisplayName("로그인하지 않으면 볼 수 없다")
    void status_비로그인() throws Exception {
        // when, then
        mockMvc.perform(get("/admin/events")).andExpect(status().is3xxRedirection());
    }
}
