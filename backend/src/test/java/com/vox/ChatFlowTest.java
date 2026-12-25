package com.vox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vox.chat.dto.SendMessageRequest;
import com.vox.chat.service.ChatService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.lang.reflect.Type;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.testcontainers.containers.PostgreSQLContainer;

/** Runs the real broker, security chain and SQL against PostgreSQL. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.jwt.secret=" + ChatFlowTest.SECRET)
class ChatFlowTest {

  static final String SECRET = "integration-test-secret-at-least-32-chars";

  @ServiceConnection
  static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:16-alpine");

  static {
    DB.start();
  }

  @LocalServerPort int port;
  @Autowired ChatService chat;
  @Autowired TestRestTemplate rest;

  @Test
  void deliversToTheReceiverOnly() throws Exception {
    var bob = listen(connect(jwt("bob", 60)), "/user/queue/dm");
    var carol = listen(connect(jwt("carol", 60)), "/user/queue/dm");

    connect(jwt("alice", 60)).send("/app/dm.send", Map.of("receiverId", "bob", "type", "TEXT", "content", "hi"));

    assertThat(bob.poll(5, TimeUnit.SECONDS)).containsEntry("content", "hi").containsEntry("senderId", "alice");
    assertThat(carol.poll(500, TimeUnit.MILLISECONDS)).isNull();
  }

  @Test
  void wildcardSubscriptionCannotReadOtherPeoplesMessages() throws Exception {
    StompSession mallory = connect(jwt("mallory", 60));
    var spy = listen(mallory, "/queue/**");

    chat.send("dave", new SendMessageRequest("erin", "private", "TEXT", null));

    assertThat(spy.poll(1, TimeUnit.SECONDS)).isNull();
    assertThat(mallory.isConnected()).isFalse();
  }

  @Test
  void clientsCannotForgeMessagesByPublishingToAUserQueue() throws Exception {
    var frank = listen(connect(jwt("frank", 60)), "/user/queue/dm");

    connect(jwt("mallory", 60)).send("/user/frank/queue/dm", Map.of("senderId", "alice", "content", "forged"));

    assertThat(frank.poll(1, TimeUnit.SECONDS)).isNull();
  }

  @Test
  void rejectsMissingInvalidAndExpiredTokens() throws Exception {
    assertThatThrownBy(() -> connect(null)).isNotNull();
    assertThatThrownBy(() -> connect("garbage")).isNotNull();

    StompSession session = connect(jwt("gina", 2));
    var heidi = listen(connect(jwt("heidi", 60)), "/user/queue/dm");
    Thread.sleep(2100);
    session.send("/app/dm.send", Map.of("receiverId", "heidi", "type", "TEXT", "content", "late"));
    assertThat(heidi.poll(1, TimeUnit.SECONDS)).isNull();
  }

  @Test
  void refusedMessagesAreReportedToTheSender() throws Exception {
    StompSession ivan = connect(jwt("ivan", 60));
    var errors = listen(ivan, "/user/queue/errors");
    ivan.send("/app/dm.send", Map.of("receiverId", "ivan", "type", "TEXT", "content", "me"));
    assertThat(errors.poll(5, TimeUnit.SECONDS)).containsEntry("message", "Cannot message yourself");
  }

  @Test
  void conversationsShowLatestMessageAndUnreadCountPerPartner() {
    chat.send("ken", new SendMessageRequest("judy", "first", "TEXT", null));
    chat.send("ken", new SendMessageRequest("judy", "second", "TEXT", null));
    chat.send("judy", new SendMessageRequest("leo", "hey leo", "TEXT", null));

    var conversations = chat.getConversations("judy");

    assertThat(conversations).extracting("partner").containsExactly("leo", "ken");
    assertThat(conversations).extracting("lastMessage").containsExactly("hey leo", "second");
    assertThat(conversations).extracting("unreadCount").containsExactly(0L, 2L);

    chat.markRead("judy", "ken");
    assertThat(chat.unreadCount("judy")).isZero();
  }

  @Test
  void restRequiresAToken() {
    assertThat(rest.getForEntity("/api/v1/conversations", String.class).getStatusCode().value()).isEqualTo(401);
  }

  private static String jwt(String subject, int seconds) {
    return Jwts.builder().subject(subject)
        .expiration(new Date(System.currentTimeMillis() + seconds * 1000L))
        .signWith(Keys.hmacShaKeyFor(SECRET.getBytes())).compact();
  }

  private StompSession connect(String token) throws Exception {
    var client = new WebSocketStompClient(new StandardWebSocketClient());
    client.setMessageConverter(new MappingJackson2MessageConverter());
    var headers = new StompHeaders();
    if (token != null) headers.add("Authorization", "Bearer " + token);
    return client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(), headers,
        new StompSessionHandlerAdapter() {}).get(5, TimeUnit.SECONDS);
  }

  private static BlockingQueue<Map<String, Object>> listen(StompSession session, String destination) throws Exception {
    var received = new LinkedBlockingQueue<Map<String, Object>>();
    session.subscribe(destination, new StompFrameHandler() {
      @Override public Type getPayloadType(StompHeaders headers) { return Map.class; }
      @Override @SuppressWarnings("unchecked") public void handleFrame(StompHeaders headers, Object payload) {
        received.add((Map<String, Object>) payload);
      }
    });
    Thread.sleep(300); // the simple broker sends no receipt for SUBSCRIBE
    return received;
  }
}
