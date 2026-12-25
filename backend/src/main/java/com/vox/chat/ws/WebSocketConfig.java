package com.vox.chat.ws;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/** Native STOMP over WebSocket at /ws. Auth happens at the STOMP CONNECT frame. */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

  private final JwtHandshakeChannelInterceptor jwtInterceptor;

  @Value("${app.cors.origins}")
  private String corsOrigins;

  private final TaskScheduler heartbeatScheduler;

  public WebSocketConfig(JwtHandshakeChannelInterceptor jwtInterceptor,
                         @Lazy @Qualifier("messageBrokerTaskScheduler") TaskScheduler heartbeatScheduler) {
    this.heartbeatScheduler = heartbeatScheduler;
    this.jwtInterceptor = jwtInterceptor;
  }

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) {
    registry.addEndpoint("/ws").setAllowedOrigins(corsOrigins.split(","));
  }

  @Override
  public void configureMessageBroker(MessageBrokerRegistry registry) {
    // shortcut: in-memory broker reaches one instance only, move to a RabbitMQ relay before scaling out
    registry.enableSimpleBroker("/queue")
        .setTaskScheduler(heartbeatScheduler)
        .setHeartbeatValue(new long[] {10_000, 10_000});
    registry.setApplicationDestinationPrefixes("/app");
    registry.setUserDestinationPrefix("/user");
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    registration.interceptors(jwtInterceptor);
  }
}
