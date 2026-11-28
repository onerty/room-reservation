package com.onerty.yeogi.customer.security;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.customer.auth.JwtTokenProvider;
import com.onerty.yeogi.customer.auth.JwtUtil;
import com.onerty.yeogi.customer.auth.TokenRevocationStore;
import com.onerty.yeogi.common.identity.token.VerifiedToken;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;
    private final CustomerUserDetailsService userDetailsService;
    private final TokenRevocationStore revocationStore;
    private final CustomerAuthenticationEntryPoint errorResponder;

    public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider,
                                   CustomerUserDetailsService userDetailsService,
                                   TokenRevocationStore revocationStore,
                                   CustomerAuthenticationEntryPoint errorResponder) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.userDetailsService = userDetailsService;
        this.revocationStore = revocationStore;
        this.errorResponder = errorResponder;
    }

    // 회원 전용 경로 관리
    private boolean isProtectedPath(String path) {
        // 예약 생성(#63)과 결제·취소(U5)는 요청자를 토큰에서 정하므로 같은 필터를 거칩니다.
        return path.startsWith("/api/users") || path.startsWith("/api/reservation") || path.startsWith("/api/payment");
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
            // 로그아웃한 접근 토큰은 회원 경로에서 401로 거부합니다(#18).
            errorResponder.write(request, response, ErrorType.LOGGED_OUT_TOKEN);
            return;
        }
        if (verified.isPresent()) {
            // sub는 users.user_id입니다(U3 BR2.2, BR2.3). typ=CUSTOMER 접근 토큰만 통과합니다.
            // 토큰의 회원이 없으면 인증하지 않고 넘깁니다. 인증이 필요한 경로는 진입점이 401로 응답합니다(#19).
            try {
                UserDetails userDetails = userDetailsService.loadUserById(Long.valueOf(verified.get().subject()));
                UsernamePasswordAuthenticationToken auth =
                        new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (UsernameNotFoundException e) {
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }
}
