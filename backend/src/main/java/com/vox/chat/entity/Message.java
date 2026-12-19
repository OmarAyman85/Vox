package com.vox.chat.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "messages")
public class Message {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "sender_id", nullable = false, length = 128)
  private String senderId;

  @Column(name = "receiver_id", nullable = false, length = 128)
  private String receiverId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private MessageType type = MessageType.TEXT;

  @Column(nullable = false, columnDefinition = "text")
  private String content = "";

  @Column(name = "image_url", columnDefinition = "text")
  private String imageUrl;

  @Column(name = "is_read", nullable = false)
  private boolean read = false;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt = Instant.now();

  public Message() {}

  public Message(String senderId, String receiverId, MessageType type, String content, String imageUrl) {
    this.senderId = senderId;
    this.receiverId = receiverId;
    this.type = type != null ? type : MessageType.TEXT;
    this.content = content != null ? content : "";
    this.imageUrl = imageUrl;
    this.createdAt = Instant.now();
  }

  public Long getId() { return id; }
  public String getSenderId() { return senderId; }
  public String getReceiverId() { return receiverId; }
  public MessageType getType() { return type; }
  public String getContent() { return content; }
  public String getImageUrl() { return imageUrl; }
  public boolean isRead() { return read; }
  public void setRead(boolean read) { this.read = read; }
  public Instant getCreatedAt() { return createdAt; }
}
