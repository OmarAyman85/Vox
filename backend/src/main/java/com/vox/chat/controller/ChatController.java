package com.vox.chat.controller;

import com.vox.chat.dto.ConversationSummary;
import com.vox.chat.dto.MessageResponse;
import com.vox.chat.dto.SendMessageRequest;
import com.vox.chat.service.ChatService;
import com.vox.common.ApiException;
import com.vox.common.RateLimiter;
import java.security.Principal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ChatController {

  private static final int MAX_MESSAGES_PER_MIN = 120;
  private static final Duration WINDOW = Duration.ofMinutes(1);

  private final ChatService chatService;
  private final RateLimiter rateLimiter;

  public ChatController(ChatService chatService, RateLimiter rateLimiter) {
    this.chatService = chatService;
    this.rateLimiter = rateLimiter;
  }

  @GetMapping("/conversations")
  public List<ConversationSummary> conversations(Principal principal) {
    return chatService.getConversations(principal.getName());
  }

  @GetMapping("/unread-count")
  public Map<String, Long> unreadCount(Principal principal) {
    return Map.of("unreadCount", chatService.unreadCount(principal.getName()));
  }

  @GetMapping("/messages/{partner}")
  public Map<String, Object> thread(
      @PathVariable String partner,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "30") int limit,
      Principal principal) {
    return chatService.getThread(principal.getName(), partner, page, limit);
  }

  @PostMapping("/messages")
  @ResponseStatus(HttpStatus.CREATED)
  public MessageResponse send(@RequestBody SendMessageRequest req, Principal principal) {
    if (!rateLimiter.allow("vox-send:" + principal.getName(), MAX_MESSAGES_PER_MIN, WINDOW)) {
      throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Sending too fast. Please slow down.");
    }
    return chatService.send(principal.getName(), req);
  }

  @PostMapping("/messages/{partner}/read")
  public Map<String, Integer> markRead(@PathVariable String partner, Principal principal) {
    return Map.of("updated", chatService.markRead(principal.getName(), partner));
  }

  @DeleteMapping("/messages/{id}")
  public ResponseEntity<Void> delete(@PathVariable Long id, Principal principal) {
    chatService.deleteOwnMessage(principal.getName(), id);
    return ResponseEntity.noContent().build();
  }
}
