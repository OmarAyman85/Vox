package com.vox.chat.ws;

import java.time.Instant;
import java.util.Set;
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
 * Guards every inbound STOMP frame: CONNECT needs a valid JWT, later frames need it unexpired, and clients
 * may only use the destinations below. Without that allowlist the simple broker accepts a subscription to
 * "/queue/**", which delivers everyone's messages, and a SEND to "/user/{id}/queue/dm", which forges them.
 */
@Component
public class JwtHandshakeChannelInterceptor implements ChannelInterceptor {

  private static final String EXPIRES_AT = "jwtExpiresAt";
  private static final Set<String> SUBSCRIPTIONS =
      Set.of("/user/queue/dm", "/user/queue/typing", "/user/queue/read", "/user/queue/errors");

  private final JwtService jwtService;

  public JwtHandshakeChannelInterceptor(JwtService jwtService) {
    this.jwtService = jwtService;
  }

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
    if (accessor == null) return message;
    StompCommand command = accessor.getCommand();
    if (StompCommand.CONNECT.equals(command)) {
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
      accessor.getSessionAttributes().put(EXPIRES_AT, verified.expiresAt());
      return message;
    }
    if (StompCommand.DISCONNECT.equals(command)) return message;

    // Heartbeats pass through here too, so an idle connection also closes soon after its token expires
    Instant expiresAt = (Instant) accessor.getSessionAttributes().get(EXPIRES_AT);
    if (expiresAt == null || Instant.now().isAfter(expiresAt)) {
      throw new MessagingException("JWT expired");
    }
    String destination = accessor.getDestination();
    if (StompCommand.SUBSCRIBE.equals(command) && (destination == null || !SUBSCRIPTIONS.contains(destination))) {
      throw new MessagingException("Subscription not allowed");
    }
    if (StompCommand.SEND.equals(command) && (destination == null || !destination.startsWith("/app/"))) {
      throw new MessagingException("Destination not allowed");
    }
    return message;
  }
}
