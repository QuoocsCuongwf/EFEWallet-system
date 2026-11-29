package com.QuoocsCuongwf.EFEWallet.WalletService.security;

import com.QuoocsCuongwf.EFEWallet.WalletService.util.JwtUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JwtAuthFilterTest {
    private JwtUtil jwtUtil;
    private RedisTemplate<Object, Object> redisTemplate;
    private JwtAuthFilter jwtAuthFilter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        jwtUtil = mock(JwtUtil.class);
        redisTemplate = mock(RedisTemplate.class);
        jwtAuthFilter = new JwtAuthFilter(jwtUtil, redisTemplate);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldRejectBlacklistedTokenWithUnauthorized() throws Exception {
        String token = "revoked-jwt-token";
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        FilterChain filterChain = mock(FilterChain.class);

        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(redisTemplate.hasKey("auth:blacklist:" + token)).thenReturn(true);

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        verify(response).sendError(HttpServletResponse.SC_UNAUTHORIZED, "Token has been revoked");
        verify(filterChain, never()).doFilter(request, response);
        verify(jwtUtil, never()).parseToken(token);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }
}
