package com.manacommunity.api.homeservice.controller;

import com.manacommunity.api.homeservice.dto.HomeServiceChatMessageRequest;
import com.manacommunity.api.homeservice.model.entity.ContextualChatMessageEntity;
import com.manacommunity.api.homeservice.service.HomeServiceContextualChatService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController("homeServiceContextualChatController")
@RequestMapping("/api/v1/home-services/chat")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class HomeServiceContextualChatController {
    private final HomeServiceContextualChatService chatService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    public ResponseEntity<ContextualChatMessageEntity> sendMessage(@RequestBody HomeServiceChatMessageRequest req,
                                                                    @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(chatService.sendMessage(req, requireUser(principal)));
    }

    @GetMapping
    public ResponseEntity<List<ContextualChatMessageEntity>> getMessages(
            @RequestParam String workerId,
            @RequestParam String residentUserId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(chatService.getChatHistory(workerId, residentUserId, requireUser(principal)));
    }

    private AppUser requireUser(UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication is required.");
        return loggedInUserService.resolve(principal);
    }
}
