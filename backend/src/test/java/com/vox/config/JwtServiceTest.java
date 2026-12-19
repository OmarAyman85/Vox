package com.vox.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

  private static final String SECRET = "shared-authy-vox-secret-key-at-least-32-chars!";

  @Test
  void verifiesValidAuthyStyleJwtAndRejectsMfaToken() {
    JwtService jwtService = new JwtService(SECRET);
    var key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    String access = Jwts.builder()
        .subject("user-123")
        .claim("email", "omar@example.com")
        .claim("roles", List.of("USER", "ADMIN"))
        .issuedAt(new Date())
        .expiration(new Date(System.currentTimeMillis() + 60_000))
        .signWith(key)
        .compact();

    var verified = jwtService.verify(access);
    assertThat(verified).isNotNull();
    assertThat(verified.subject()).isEqualTo("user-123");
    assertThat(verified.email()).isEqualTo("omar@example.com");
    assertThat(verified.roles()).containsExactly("USER", "ADMIN");

    String mfa = Jwts.builder()
        .subject("user-123")
        .claim("purpose", "mfa")
        .issuedAt(new Date())
        .expiration(new Date(System.currentTimeMillis() + 60_000))
        .signWith(key)
        .compact();
    assertThat(jwtService.verify(mfa)).isNull();
  }
}
