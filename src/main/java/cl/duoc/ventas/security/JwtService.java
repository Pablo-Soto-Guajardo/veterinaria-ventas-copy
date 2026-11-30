package cl.duoc.ventas.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

// Este JwtService NO genera tokens ni consulta usuarios: solo valida los
// tokens firmados por el backend Auth con el mismo JWT_SECRET (Guía 17).
@Service
public class JwtService {
  @Value("${app.jwt.secret}") private String secret;
  @Value("${app.jwt.issuer}") private String issuer;

  private SecretKey clave() {
    return Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
  }

  public Claims validar(String token) {
    return Jwts.parser()
      .verifyWith(clave())
      .requireIssuer(issuer)
      .build()
      .parseSignedClaims(token)
      .getPayload();
  }
}
