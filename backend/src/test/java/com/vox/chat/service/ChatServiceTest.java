package com.vox.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vox.chat.dto.SendMessageRequest;
import com.vox.chat.entity.Message;
import com.vox.chat.entity.MessageType;
import com.vox.chat.repository.MessageRepository;
import com.vox.common.ApiException;
import com.vox.common.RateLimiter;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

  @Mock private MessageRepository messageRepository;
  @Mock private SimpMessagingTemplate messagingTemplate;

  private ChatService service;

  @BeforeEach
  void setUp() {
    service = new ChatService(messageRepository, messagingTemplate, new RateLimiter());
  }

  @Test
  void sendPersistsTextMessageAndPushesToReceiverAndSender() {
    when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));

    var res = service.send("alice", new SendMessageRequest("bob", "Hello!", "TEXT", null));

    assertThat(res.senderId()).isEqualTo("alice");
    assertThat(res.receiverId()).isEqualTo("bob");
    assertThat(res.content()).isEqualTo("Hello!");
    assertThat(res.type()).isEqualTo("TEXT");
    verify(messagingTemplate).convertAndSendToUser(eq("bob"), eq("/queue/dm"), any());
    verify(messagingTemplate).convertAndSendToUser(eq("alice"), eq("/queue/dm"), any());
  }

  @Test
  void sendRejectsSelfMessageAndEmptyText() {
    assertThatThrownBy(() -> service.send("alice", new SendMessageRequest("alice", "hi", "TEXT", null)))
        .isInstanceOf(ApiException.class);
    assertThatThrownBy(() -> service.send("alice", new SendMessageRequest("bob", "   ", "TEXT", null)))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void sendRejectsImageUrlsThatWereNotUploadedHere() {
    assertThatThrownBy(() -> service.send("alice", new SendMessageRequest("bob", "", "IMAGE", "https://evil.example/pixel.png")))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void deleteOwnMessageRejectsSomeoneElsesMessage() {
    Message msg = new Message("bob", "alice", MessageType.TEXT, "secret", null);
    when(messageRepository.findById(99L)).thenReturn(Optional.of(msg));

    assertThatThrownBy(() -> service.deleteOwnMessage("alice", 99L))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("own messages");
  }
}
