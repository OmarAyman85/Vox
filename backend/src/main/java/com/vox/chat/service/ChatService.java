package com.vox.chat.service;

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

  private final MessageRepository messageRepository;
  private final SimpMessagingTemplate messagingTemplate;

  public ChatService(MessageRepository messageRepository, SimpMessagingTemplate messagingTemplate) {
    this.messageRepository = messageRepository;
    this.messagingTemplate = messagingTemplate;
  }

  @Transactional(readOnly = true)
  public List<ConversationSummary> getConversations(String me) {
    List<Message> all = messageRepository.findAllForUserOrderByCreatedAtDesc(me);
    Map<String, Message> latestByPartner = new LinkedHashMap<>();
    Map<String, Long> unreadByPartner = new HashMap<>();

    for (Message m : all) {
      String partner = m.getSenderId().equals(me) ? m.getReceiverId() : m.getSenderId();
      latestByPartner.putIfAbsent(partner, m);
      if (m.getReceiverId().equals(me) && !m.isRead()) {
        unreadByPartner.merge(partner, 1L, Long::sum);
      }
    }

    return latestByPartner.entrySet().stream()
        .map(e -> {
          Message last = e.getValue();
          return new ConversationSummary(
              e.getKey(),
              last.getContent(),
              last.getType().name(),
              last.getSenderId(),
              last.getCreatedAt(),
              unreadByPartner.getOrDefault(e.getKey(), 0L));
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
    if (req == null || req.receiverId() == null || req.receiverId().isBlank()) {
      throw new ApiException(422, "receiverId is required");
    }
    String receiver = req.receiverId().trim();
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
    if (content.length() > 4000) {
      throw new ApiException(422, "Message content exceeds 4000 characters");
    }

    Message saved = messageRepository.save(new Message(senderId, receiver, type, content, imageUrl));
    MessageResponse dto = MessageResponse.from(saved);

    // Push live to receiver and echo to sender's other connected tabs/devices
    messagingTemplate.convertAndSendToUser(receiver, "/queue/dm", dto);
    messagingTemplate.convertAndSendToUser(senderId, "/queue/dm", dto);
    return dto;
  }

  @Transactional
  public int markRead(String me, String partner) {
    int updated = messageRepository.markThreadRead(me, partner);
    if (updated > 0) {
      messagingTemplate.convertAndSendToUser(partner, "/queue/read", Map.of("reader", me, "count", updated));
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
}
