package com.garagepro.controller;

import com.garagepro.dto.ApiDtos.AiChatRequest;
import com.garagepro.service.AiService;
import com.garagepro.service.CurrentUserService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/ai")
public class AiController {
    private final AiService ai;
    private final CurrentUserService current;

    public AiController(AiService ai, CurrentUserService current) {
        this.ai = ai;
        this.current = current;
    }

    @PostMapping("/assistant")
    public Map<String, Object> ask(@Valid @RequestBody AiChatRequest body) {
        return ai.ask(current.get().getId(), body.message());
    }
}
