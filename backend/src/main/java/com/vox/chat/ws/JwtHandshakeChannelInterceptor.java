package com.vox.chat.ws;

import com.vox.config.JwtService;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

/**
 * Authenticates STOMP CONNECT frames using the same Bearer JWT as REST endpoints.
 * Rejects unauthenticated or invalid CONNECT attempts immediately.
 */
@Component
public class JwtHandshakeChannelInterceptor implements ChannelInterceptor {

  private final JwtService jwtService;

  public JwtHandshakeChannelInterceptor(JwtService jwtService) {
    this.jwtService = jwtService;
  }

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
    if (accessor != null && StompCommand.CONNECT.equals(accessor.getCommand())) {
      String header = accessor.getFirstNativeHeader("Authorization");
      if (header == null || !header.startsWith("Bearer ")) {
        throw new MessagingException("Missing Authorization header on STOMP CONNECT");
      }
      var verified = jwtService.verify(header.substring(7).trim());
      if (verified == null) {
        throw new MessagingException("Invalid or expired JWT on STOMP CONNECT");
      }
      var authorities = verified.roles().stream().map(SimpleGrantedAuthority::new).toList();
      accessor.setUser(new UsernamePasswordAuthenticationToken(verified.subject(), null, authorities));
    }
    return message;
  }
}
