package com.vox.chat.ws;

import com.vox.common.ApiException;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.simp.annotation.SendToUser;
import com.vox.chat.dto.SendMessageRequest;
import com.vox.chat.dto.TypingEvent;
import com.vox.chat.service.ChatService;
import java.security.Principal;
import java.util.Map;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

@Controller
public class ChatWebSocketController {

  private final ChatService chatService;
  private final SimpMessagingTemplate messagingTemplate;

  public ChatWebSocketController(ChatService chatService, SimpMessagingTemplate messagingTemplate) {
    this.chatService = chatService;
    this.messagingTemplate = messagingTemplate;
  }

  @MessageMapping("/dm.send")
  public void send(@Payload SendMessageRequest req, Principal principal) {
    if (principal == null) return;
    chatService.send(principal.getName(), req);
  }

  /** Tells the sender why a frame was refused instead of dropping it silently. */
  @MessageExceptionHandler(ApiException.class)
  @SendToUser(destinations = "/queue/errors", broadcast = false)
  public Map<String, String> handleRejected(ApiException ex) {
    return Map.of("message", ex.getMessage());
  }

  @MessageMapping("/dm.typing")
  public void typing(@Payload TypingEvent event, Principal principal) {
    if (principal == null || event == null || event.receiverId() == null || event.receiverId().isBlank()) return;
    messagingTemplate.convertAndSendToUser(
        event.receiverId().trim(),
        "/queue/typing",
        Map.of("sender", principal.getName(), "typing", event.typing()));
  }

  @MessageMapping("/dm.read")
  public void read(@Payload Map<String, String> payload, Principal principal) {
    if (principal == null || payload == null) return;
    String partner = payload.get("partner");
    if (partner != null && !partner.isBlank()) {
      chatService.markRead(principal.getName(), partner.trim());
    }
  }
}
