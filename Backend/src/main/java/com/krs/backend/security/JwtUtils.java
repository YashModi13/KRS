package com.krs.backend.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SecurityException;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.io.Decoders;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.Key;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;

@Component
public class JwtUtils {
    private static final Logger logger = LoggerFactory.getLogger(JwtUtils.class);

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Value("${jwt.expiration}")
    private int jwtExpirationMs;

    private Key key() {
        return Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtSecret));
    }

    public String generateJwtToken(String username, String role, String passwordHash) {
        // Store last 8 chars of bcrypt hash as a fingerprint
        String fingerprint = passwordHash != null && passwordHash.length() > 8
                ? passwordHash.substring(passwordHash.length() - 8)
                : "";
        Instant now = Instant.now(Clock.systemUTC());
        return Jwts.builder()
                .setSubject(username)
                .claim("role", role)
                .claim("pwdfp", fingerprint)
                .setIssuedAt(Date.from(now))
                .setExpiration(Date.from(now.plusMillis(jwtExpirationMs)))
                .signWith(key(), SignatureAlgorithm.HS256)
                .compact();
    }

    private static final long PASSWORD_RESET_TTL_MS = 10L * 60L * 1000L;

    public String generatePasswordResetToken(String username, String passwordHash) {
        String fingerprint = passwordHash != null && passwordHash.length() > 8
                ? passwordHash.substring(passwordHash.length() - 8)
                : "";
        Instant now = Instant.now(Clock.systemUTC());
        return Jwts.builder()
                .setSubject(username)
                .claim("purpose", "PASSWORD_RESET")
                .claim("pwdfp", fingerprint)
                .setIssuedAt(Date.from(now))
                .setExpiration(Date.from(now.plusMillis(PASSWORD_RESET_TTL_MS)))
                .signWith(key(), SignatureAlgorithm.HS256)
                .compact();
    }

    public String getPurposeFromJwtToken(String token) {
        return Jwts.parserBuilder().setSigningKey(key()).build()
                .parseClaimsJws(token).getBody().get("purpose", String.class);
    }

    public String getUserNameFromJwtToken(String token) {
        return Jwts.parserBuilder().setSigningKey(key()).build()
                .parseClaimsJws(token).getBody().getSubject();
    }

    public String getPasswordFingerprintFromJwtToken(String token) {
        return Jwts.parserBuilder().setSigningKey(key()).build()
                .parseClaimsJws(token).getBody().get("pwdfp", String.class);
    }

    public boolean validateJwtToken(String authToken) {
        try {
            Jwts.parserBuilder().setSigningKey(key()).build().parseClaimsJws(authToken);
            return true;
        } catch (SecurityException e) {
            logger.error("Invalid JWT signature: {}", e.getMessage());
        } catch (MalformedJwtException e) {
            logger.error("Invalid JWT token: {}", e.getMessage());
        } catch (ExpiredJwtException e) {
            logger.error("JWT token is expired: {}", e.getMessage());
        } catch (UnsupportedJwtException e) {
            logger.error("JWT token is unsupported: {}", e.getMessage());
        } catch (IllegalArgumentException e) {
            logger.error("JWT claims string is empty: {}", e.getMessage());
        }
        return false;
    }
}
