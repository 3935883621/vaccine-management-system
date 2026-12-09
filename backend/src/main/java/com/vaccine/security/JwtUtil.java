package com.vaccine.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 工具：签发与解析登录态 token（携带主体 ID 与角色）
 */
@Component
public class JwtUtil {

    private final SecretKey key;
    private final long expirationMs;

    public JwtUtil(@Value("${jwt.secret}") String secret,
                   @Value("${jwt.expiration-ms}") long expirationMs) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationMs;
    }

    /** 签发 token：sub = 账号主键 ID，claim.role = 角色 */
    public String generateToken(Long userId, Role role) {
        return generateToken(userId,role,0L);
    }

    public String generateToken(Long userId, Role role, long version) {
        Date now = new Date();
        return Jwts.builder()
                .issuer("single-institution-v13")
                .subject(String.valueOf(userId))
                .claim("role", role.name())
                .claim("version", version)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expirationMs))
                .signWith(key)
                .compact();
    }

    /** 解析并校验 token，签名/过期无效时抛出 JwtException */
    public Claims parseToken(String token) {
        return Jwts.parser()
                .requireIssuer("single-institution-v13")
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
