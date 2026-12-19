package com.vox.chat.dto;

import java.time.Instant;

public record ConversationSummary(
    String partner,
    String lastMessage,
    String lastMessageType,
    String lastSenderId,
    Instant sentAt,
    long unreadCount) {}
