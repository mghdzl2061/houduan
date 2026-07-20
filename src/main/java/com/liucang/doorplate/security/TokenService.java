package com.liucang.doorplate.security;

import com.liucang.doorplate.common.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;

@Service
public class TokenService {
    private final byte[] secret;
    private final long tokenHours;

    public TokenService(@Value("${app.token-secret}") String secret,
                        @Value("${app.token-hours:24}") long tokenHours) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.tokenHours = tokenHours;
    }

    public String create(LoginUser user) {
        long expiresAt = Instant.now().plus(tokenHours, ChronoUnit.HOURS).getEpochSecond();
        String payload = user.id() + "|" + safe(user.username()) + "|" + safe(user.realName()) + "|" + user.role() + "|" + expiresAt;
        String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return encoded + "." + sign(encoded);
    }

    public LoginUser parse(String token) {
        try {
            String[] pieces = token.split("\\.");
            if (pieces.length != 2 || !constantTimeEquals(sign(pieces[0]), pieces[1])) {
                throw new BusinessException(401, "登录状态无效，请重新登录");
            }
            String payload = new String(Base64.getUrlDecoder().decode(pieces[0]), StandardCharsets.UTF_8);
            String[] values = payload.split("\\|", -1);
            if (values.length != 5 || Long.parseLong(values[4]) < Instant.now().getEpochSecond()) {
                throw new BusinessException(401, "登录已过期，请重新登录");
            }
            return new LoginUser(Long.parseLong(values[0]), values[1], values[2], values[3]);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(401, "登录状态无效，请重新登录");
        }
    }

    private String sign(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("无法生成登录凭证", e);
        }
    }

    private String safe(String value) {
        return value == null ? "" : value.replace("|", "");
    }

    private boolean constantTimeEquals(String a, String b) {
        if (a.length() != b.length()) return false;
        int result = 0;
        for (int i = 0; i < a.length(); i++) result |= a.charAt(i) ^ b.charAt(i);
        return result == 0;
    }
}

