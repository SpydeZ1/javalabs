package org.example.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;

@Component
public class JwtService {

    public static final String CLAIM_TYPE = "type";
    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private static final String ALGORITHM = "HS256";
    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;
    private final JwtParser parser;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    public JwtService(@Value("${app.jwt.secret:}") String secret,
                      @Value("${app.jwt.access-ttl:PT15M}") Duration accessTtl,
                      @Value("${app.jwt.refresh-ttl:P7D}") Duration refreshTtl) {
        byte[] bytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET должен содержать не менее " + MIN_SECRET_BYTES + " байт");
        }
        if (accessTtl.isZero() || accessTtl.isNegative() || refreshTtl.isZero() || refreshTtl.isNegative()) {
            throw new IllegalStateException("Время жизни токенов должно быть положительным");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.parser = Jwts.parser().verifyWith(key).build();
        this.accessTtl = accessTtl;
        this.refreshTtl = refreshTtl;
    }

    public IssuedToken createAccessToken(String username) {
        return create(username, TYPE_ACCESS, accessTtl);
    }

    public IssuedToken createRefreshToken(String username) {
        return create(username, TYPE_REFRESH, refreshTtl);
    }

    public String parseAccessToken(String token) {
        return parse(token, TYPE_ACCESS).getSubject();
    }

    public String parseRefreshToken(String token) {
        return parse(token, TYPE_REFRESH).getSubject();
    }

    private IssuedToken create(String username, String type, Duration ttl) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expiry = now.plus(ttl);
        String value = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(username)
                .claim(CLAIM_TYPE, type)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        return new IssuedToken(value, expiry);
    }

    private Claims parse(String token, String expectedType) {
        try {
            Jws<Claims> jws = parser.parseSignedClaims(token);
            if (!ALGORITHM.equals(jws.getHeader().getAlgorithm())) {
                throw new InvalidTokenException();
            }
            Claims claims = jws.getPayload();
            if (isBlank(claims.getSubject()) || isBlank(claims.getId()) || claims.getExpiration() == null
                    || !expectedType.equals(claims.get(CLAIM_TYPE, String.class))) {
                throw new InvalidTokenException();
            }
            return claims;
        } catch (JwtException | IllegalArgumentException e) {
            throw new InvalidTokenException();
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
