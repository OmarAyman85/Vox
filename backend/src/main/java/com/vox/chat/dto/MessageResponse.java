package com.vox.chat.dto;

import com.vox.chat.entity.Message;
import java.time.Instant;

public record MessageResponse(
    Long id,
    String senderId,
    String receiverId,
    String type,
    String content,
    String imageUrl,
    boolean read,
    Instant createdAt) {

  public static MessageResponse from(Message m) {
    return new MessageResponse(
        m.getId(),
        m.getSenderId(),
        m.getReceiverId(),
        m.getType().name(),
        m.getContent(),
        m.getImageUrl(),
        m.isRead(),
        m.getCreatedAt());
  }
}
