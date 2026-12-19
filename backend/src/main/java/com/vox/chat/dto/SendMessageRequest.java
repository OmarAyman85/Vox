package com.vox.chat.dto;

public record SendMessageRequest(
    String receiverId,
    String content,
    String type,
    String imageUrl) {}
