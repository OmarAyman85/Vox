package com.vox.chat.dto;

public record TypingEvent(String receiverId, boolean typing) {}
