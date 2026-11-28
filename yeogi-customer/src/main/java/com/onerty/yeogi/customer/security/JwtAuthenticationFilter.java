package com.onerty.yeogi.customer.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.util.BaseResponse;
import com.onerty.yeogi.customer.auth.JwtTokenProvider;
import com.onerty.yeogi.customer.auth.JwtUtil;
import com.onerty.yeogi.customer.auth.TokenRevocationStore;
import com.onerty.yeogi.common.identity.token.VerifiedToken;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;
    private final CustomerUserDetailsService userDetailsService;
    private final TokenRevocationStore revocationStore;
    private final ObjectMapper objectMapper;

    public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider,
                                   CustomerUserDetailsService userDetailsService,
                                   TokenRevocationStore revocationStore,
                                   ObjectMapper objectMapper) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.userDetailsService = userDetailsService;
        this.revocationStore = revocationStore;
        this.objectMapper = objectMapper;
    }

    // 회원 전용 경로 관리
    private boolean isProtectedPath(String path) {
        return path.startsWith("/api/users");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();

        if (!isProtectedPath(path)) {
            // 비회원 경로면 바로 통과
            filterChain.doFilter(request, response);
            return;
        }

        String token = JwtUtil.removeBearerPrefix(request.getHeader("Authorization"));
        Optional<VerifiedToken> verified = token == null ? Optional.empty() : jwtTokenProvider.verifyAccess(token);
        if (verified.isPresent() && revocationStore.isBlacklisted(token)) {
            // 로그아웃한 접근 토큰은 회원 경로에서 401로 거부합니다(#18). 토큰 없는 요청의 처리는 바꾸지 않습니다(#19 범위).
            reject(request, response, ErrorType.LOGGED_OUT_TOKEN);
            return;
        }
        if (verified.isPresent()) {
            // sub는 users.user_id입니다(U3 BR2.2, BR2.3). typ=CUSTOMER 접근 토큰만 통과합니다.
            UserDetails userDetails = userDetailsService.loadUserById(Long.valueOf(verified.get().subject()));
            UsernamePasswordAuthenticationToken auth =
                    new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
            SecurityContextHolder.getContext().setAuthentication(auth);
        }
        filterChain.doFilter(request, response);
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, ErrorType errorType) throws IOException {
        response.setStatus(errorType.getHttpStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), new BaseResponse.error("uri=" + request.getRequestURI(), errorType));
    }
}
