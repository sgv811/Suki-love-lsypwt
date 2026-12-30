package com.suki.server.module.identity.controller;

import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.common.util.TimeSupport;
import com.suki.server.config.properties.JwtProperties;
import com.suki.server.framework.security.ClientIpResolver;
import com.suki.server.module.identity.dto.request.LoginRequest;
import com.suki.server.module.identity.dto.response.TokensResponse;
import com.suki.server.module.identity.service.AuthService;
import com.suki.server.module.identity.service.SessionPurpose;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/admin/auth/browser", consumes = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class AdminBrowserSessionController
{
    private static final String COOKIE = "suki_admin_refresh";
    private static final String COOKIE_PATH = "/api/admin/auth/browser";
    private final AuthService auth;
    private final ClientIpResolver ipResolver;
    private final JwtProperties properties;

    @PostMapping("/login")
    public ResponseEntity<BrowserAccess> login(@RequestBody LoginRequest request, HttpServletRequest servlet)
    {
        TokensResponse tokens = auth.login(request.username(), request.password(), ipResolver.resolve(servlet), SessionPurpose.ADMIN);
        return reply(tokens, servlet);
    }

    @PostMapping("/refresh")
    public ResponseEntity<BrowserAccess> refresh(@CookieValue(value = COOKIE, required = false) String refresh,
            @RequestBody BrowserRefresh request, HttpServletRequest servlet)
    {
        if (refresh == null)
            throw new ApiException(HttpStatus.UNAUTHORIZED, ApiErrorCode.REFRESH_INVALID, ApiMessages.REFRESH_EXPIRED);
        return reply(auth.refresh(refresh, request.requestId(), SessionPurpose.ADMIN), servlet);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@CookieValue(value = COOKIE, required = false) String refresh,
            HttpServletRequest servlet)
    {
        if (refresh != null)
        {
            try
            {
                auth.logout(null, refresh, SessionPurpose.ADMIN);
            }
            catch (ApiException error)
            {
                if (error.status() != HttpStatus.UNAUTHORIZED) throw error;
            }
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie("", 0, servlet).toString()).build();
    }

    private ResponseEntity<BrowserAccess> reply(TokensResponse tokens, HttpServletRequest servlet)
    {
        long maxAge = Math.max(0L, tokens.refreshExpiresAt() - TimeSupport.nowEpochSecond());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie(tokens.refreshToken(), maxAge, servlet).toString())
                .body(new BrowserAccess(tokens.accessToken(), tokens.accessExpiresAt()));
    }

    private ResponseCookie cookie(String value, long maxAge, HttpServletRequest servlet)
    {
        return ResponseCookie.from(COOKIE, value)
                .path(COOKIE_PATH).maxAge(maxAge).httpOnly(true).sameSite("Strict")
                .secure(properties.isAdminCookieSecure() || servlet.isSecure()).build();
    }

    public record BrowserRefresh(UUID requestId) {}
    public record BrowserAccess(String accessToken, long accessExpiresAt) {}
}
