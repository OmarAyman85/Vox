package com.vox.chat.controller;

import com.vox.chat.dto.ConversationSummary;
import com.vox.chat.dto.MessageResponse;
import com.vox.chat.dto.SendMessageRequest;
import com.vox.chat.service.ChatService;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ChatController {

  private final ChatService chatService;

  public ChatController(ChatService chatService) {
    this.chatService = chatService;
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
