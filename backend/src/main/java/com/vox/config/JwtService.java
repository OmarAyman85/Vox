package com.vox.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Stateless HS256 JWT verifier compatible with Authy and Kyvane tokens.
 * Pads short dev secrets to 32 bytes the same way Authy does.
 */
@Service
public class JwtService {

  private final SecretKey key;

  public JwtService(@Value("${app.jwt.secret}") String secret) {
    byte[] raw = secret.getBytes(StandardCharsets.UTF_8);
    if (raw.length < 32) {
      byte[] padded = new byte[32];
      System.arraycopy(raw, 0, padded, 0, raw.length);
      raw = padded;
    }
    this.key = Keys.hmacShaKeyFor(raw);
  }

  public record VerifiedUser(String subject, String email, List<String> roles) {}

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
      if (sub == null || sub.isBlank()) return null;
      String email = claims.get("email", String.class);
      Object rolesRaw = claims.get("roles");
      List<String> roles = rolesRaw instanceof List<?> list
          ? list.stream().map(Object::toString).toList()
          : List.of("USER");
      return new VerifiedUser(sub, email, roles);
    } catch (JwtException | IllegalArgumentException e) {
      return null;
    }
  }
}
