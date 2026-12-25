package com.vox.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Verifies HS256 access tokens issued by Authy, without calling it. */
@Service
public class JwtService {

  private final SecretKey key;

  public JwtService(@Value("${app.jwt.secret}") String secret) {
    // Fails at startup on secrets under 256 bits, which are too weak for HS256
    this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
  }

  public record VerifiedUser(String subject, String email, List<String> roles, Instant expiresAt) {}

  public VerifiedUser verify(String token) {
    try {
      Claims claims = Jwts.parser()
          .verifyWith(key)
          .build()
          .parseSignedClaims(token)
          .getPayload();
      if ("mfa".equals(claims.get("purpose"))) {
        return null;
      }
      String sub = claims.getSubject();
      if (sub == null || sub.isBlank() || claims.getExpiration() == null) return null;
      if (Boolean.TRUE.equals(claims.get("mfaEnabled")) && !Boolean.TRUE.equals(claims.get("mfaVerified"))) return null;
      String email = claims.get("email", String.class);
      Object rolesRaw = claims.get("roles");
      List<String> roles = rolesRaw instanceof List<?> list
          ? list.stream().map(Object::toString).toList()
          : List.of("USER");
      return new VerifiedUser(sub, email, roles, claims.getExpiration().toInstant());
    } catch (JwtException | IllegalArgumentException e) {
      return null;
    }
  }
}
