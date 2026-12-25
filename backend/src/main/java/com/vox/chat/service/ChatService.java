package com.vox.chat.service;

import com.vox.chat.repository.MessageRepository.UnreadCount;
import com.vox.common.RateLimiter;
import java.time.Duration;
import java.util.Comparator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.vox.chat.dto.ConversationSummary;
import com.vox.chat.dto.MessageResponse;
import com.vox.chat.dto.SendMessageRequest;
import com.vox.chat.entity.Message;
import com.vox.chat.entity.MessageType;
import com.vox.chat.repository.MessageRepository;
import com.vox.common.ApiException;
import java.util.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChatService {

  private static final int MAX_MESSAGES_PER_MIN = 120;
  private static final Pattern UPLOADED_IMAGE = Pattern.compile("/storage/chat/[0-9a-f-]{36}\\.(jpg|png|gif|webp)");

  private final MessageRepository messageRepository;
  private final SimpMessagingTemplate messagingTemplate;
  private final RateLimiter rateLimiter;

  public ChatService(MessageRepository messageRepository, SimpMessagingTemplate messagingTemplate, RateLimiter rateLimiter) {
    this.rateLimiter = rateLimiter;
    this.messageRepository = messageRepository;
    this.messagingTemplate = messagingTemplate;
  }

  @Transactional(readOnly = true)
  public List<ConversationSummary> getConversations(String me) {
    Map<String, Long> unread = messageRepository.countUnreadByPartner(me).stream()
        .collect(Collectors.toMap(UnreadCount::getPartner, UnreadCount::getUnread));

    return messageRepository.findLatestPerConversation(me).stream()
        .sorted(Comparator.comparing(Message::getCreatedAt).reversed())
        .map(last -> {
          String partner = last.getSenderId().equals(me) ? last.getReceiverId() : last.getSenderId();
          return new ConversationSummary(
              partner,
              last.getContent(),
              last.getType().name(),
              last.getSenderId(),
              last.getCreatedAt(),
              unread.getOrDefault(partner, 0L));
        })
        .toList();
  }

  @Transactional(readOnly = true)
  public Map<String, Object> getThread(String me, String partner, int page, int limit) {
    int safePage = Math.max(1, page);
    int safeLimit = Math.min(Math.max(1, limit), 100);
    Page<Message> result = messageRepository.findThread(me, partner, PageRequest.of(safePage - 1, safeLimit));
    List<MessageResponse> chronological = new ArrayList<>(result.getContent().stream().map(MessageResponse::from).toList());
    Collections.reverse(chronological);
    return Map.of(
        "messages", chronological,
        "page", safePage,
        "limit", safeLimit,
        "total", result.getTotalElements(),
        "totalPages", result.getTotalPages());
  }

  @Transactional
  public MessageResponse send(String senderId, SendMessageRequest req) {
    // Checked here so REST and STOMP share one limit
    if (!rateLimiter.allow("vox-send:" + senderId, MAX_MESSAGES_PER_MIN, Duration.ofMinutes(1))) {
      throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Sending too fast. Please slow down.");
    }
    if (req == null || req.receiverId() == null || req.receiverId().isBlank()) {
      throw new ApiException(422, "receiverId is required");
    }
    String receiver = req.receiverId().trim();
    if (receiver.length() > 128) {
      throw new ApiException(422, "receiverId is too long");
    }
    if (receiver.equals(senderId)) {
      throw new ApiException(422, "Cannot message yourself");
    }
    MessageType type = "IMAGE".equalsIgnoreCase(req.type()) ? MessageType.IMAGE : MessageType.TEXT;
    String content = req.content() != null ? req.content().trim() : "";
    String imageUrl = req.imageUrl() != null && !req.imageUrl().isBlank() ? req.imageUrl().trim() : null;

    if (type == MessageType.TEXT && content.isEmpty()) {
      throw new ApiException(422, "Message content is required");
    }
    if (type == MessageType.IMAGE && imageUrl == null) {
      throw new ApiException(422, "imageUrl is required for IMAGE messages");
    }
    // Arbitrary URLs would let a sender track the reader's IP address
    if (imageUrl != null && !UPLOADED_IMAGE.matcher(imageUrl).matches()) {
      throw new ApiException(422, "imageUrl must come from the upload endpoint");
    }
    if (content.length() > 4000) {
      throw new ApiException(422, "Message content exceeds 4000 characters");
    }

    Message saved = messageRepository.save(new Message(senderId, receiver, type, content, imageUrl));
    MessageResponse dto = MessageResponse.from(saved);

    // Push live to receiver and echo to sender's other connected tabs/devices
    afterCommit(() -> {
      messagingTemplate.convertAndSendToUser(receiver, "/queue/dm", dto);
      messagingTemplate.convertAndSendToUser(senderId, "/queue/dm", dto);
    });
    return dto;
  }

  @Transactional
  public int markRead(String me, String partner) {
    int updated = messageRepository.markThreadRead(me, partner);
    if (updated > 0) {
      afterCommit(() ->
          messagingTemplate.convertAndSendToUser(partner, "/queue/read", Map.of("reader", me, "count", updated)));
    }
    return updated;
  }

  @Transactional
  public void deleteOwnMessage(String me, Long messageId) {
    Message msg = messageRepository.findById(messageId)
        .orElseThrow(() -> new ApiException(404, "Message not found"));
    if (!msg.getSenderId().equals(me)) {
      throw new ApiException(403, "You can only delete your own messages");
    }
    messageRepository.delete(msg);
  }

  @Transactional(readOnly = true)
  public long unreadCount(String me) {
    return messageRepository.countByReceiverIdAndReadFalse(me);
  }

  /** Never announce a message that a rollback could still erase. */
  private static void afterCommit(Runnable push) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      push.run();
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
      @Override
      public void afterCommit() {
        push.run();
      }
    });
  }
}
