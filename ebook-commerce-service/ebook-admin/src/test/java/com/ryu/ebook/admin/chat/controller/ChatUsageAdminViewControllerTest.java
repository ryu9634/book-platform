package com.ryu.ebook.admin.chat.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ryu.ebook.admin.chat.dto.ChatSettingForm;
import com.ryu.ebook.admin.chat.dto.ChatUsageSummary;
import com.ryu.ebook.admin.chat.service.ChatUsageAdminService;
import com.ryu.ebook.admin.support.AdminWebSecurityTest;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ChatUsageAdminViewController.class)
@AdminWebSecurityTest
class ChatUsageAdminViewControllerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 8);

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ChatUsageAdminService chatUsageAdminService;

    @BeforeEach
    void setUp() {
        ChatSettingForm form = new ChatSettingForm();
        form.setEnabled(true);
        form.setDefaultDailyTokenLimit(20_000L);
        form.setGlobalDailyTokenLimit(1_000_000L);
        given(chatUsageAdminService.today()).willReturn(TODAY);
        given(chatUsageAdminService.settingForm()).willReturn(form);
        given(chatUsageAdminService.summary(TODAY)).willReturn(new ChatUsageSummary(12_345, 7, 0.12, 1_000_000L, 1));
        given(chatUsageAdminService.usage(eq(TODAY), any())).willReturn(Page.empty(PageRequest.of(0, 20)));
    }

    @Test
    @DisplayName("사용량 화면은 현재 설정과 하루 합계를 보여 준다")
    void list_화면표시() throws Exception {
        mockMvc.perform(get("/admin/chat-usage").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("12,345")))
                .andExpect(content().string(containsString("이 날짜에는 사용 기록이 없습니다.")));
    }

    @Test
    @DisplayName("한도를 비우면 저장하지 않고 입력란 아래에 이유를 보여 준다")
    void changeSetting_빈값_필드오류() throws Exception {
        mockMvc.perform(post("/admin/chat-usage/settings").with(user("admin").roles("ADMIN")).with(csrf())
                        .param("defaultDailyTokenLimit", "")
                        .param("globalDailyTokenLimit", "1000000"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("chatSettingForm", "defaultDailyTokenLimit"))
                .andExpect(content().string(containsString("기본 일일 한도를 입력해 주세요.")));
        verify(chatUsageAdminService, never()).changeSetting(anyBoolean(), anyLong(), anyLong(), any());
    }
}
