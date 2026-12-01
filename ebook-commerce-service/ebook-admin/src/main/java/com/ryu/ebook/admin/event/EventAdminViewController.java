package com.ryu.ebook.admin.event;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/events")
@RequiredArgsConstructor
public class EventAdminViewController {

    private final EventAdminService eventAdminService;

    @GetMapping
    public String status(Model model) {
        model.addAttribute("status", eventAdminService.status());
        return "admin/event/status";
    }

    // 실패 원인(검색 엔진, 임베딩 모델 등)을 고친 뒤 누릅니다.
    @PostMapping("/dead-letters/replay")
    public String replayDeadLetters(RedirectAttributes redirectAttributes) {
        try {
            int count = eventAdminService.replayDeadLetters();
            redirectAttributes.addFlashAttribute("message", "실패한 이벤트를 다시 보냈습니다. (" + count + "건)");
        } catch (DeadLetterReplayException e) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Kafka에 연결하지 못해 전부 다시 보내지 못했습니다. 다시 누르면 남은 것부터 이어서 보냅니다.");
        }
        return "redirect:/admin/events";
    }
}
