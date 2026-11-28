package com.onerty.yeogi.customer.security;

import com.onerty.yeogi.customer.auth.JwtTokenProvider;
import com.onerty.yeogi.customer.auth.TokenRevocationStore;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    static final String ME_PATH = "/api/users/v1/auth/me";
    static final String RESERVATION_PATH = "/api/reservation";
    static final String PAYMENT_PATH = "/api/payment";

    private final JwtTokenProvider jwtTokenProvider;
    private final CustomerUserDetailsService customerUserDetailsService;
    private final TokenRevocationStore tokenRevocationStore;
    private final CustomerAuthenticationEntryPoint authenticationEntryPoint;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // 현재 인증 주체를 읽는 경로만 인증을 요구합니다(#19). 그 밖의 공개 흐름은 그대로 둡니다.
                        .requestMatchers(HttpMethod.GET, ME_PATH).authenticated()
                        .requestMatchers(HttpMethod.POST, RESERVATION_PATH).authenticated() // 예약자 = 인증 주체(#63)
                        .requestMatchers(HttpMethod.POST, PAYMENT_PATH).authenticated() // 결제자 = 예약한 회원(U5, C6)
                        .requestMatchers(HttpMethod.DELETE, PAYMENT_PATH).authenticated() // 취소자 = 예약한 회원(U5, C6)
                        .requestMatchers("/api/**").permitAll()
                        .anyRequest().authenticated()
                )
                .exceptionHandling(e -> e.authenticationEntryPoint(authenticationEntryPoint))
                .addFilterBefore(
                        new JwtAuthenticationFilter(jwtTokenProvider, customerUserDetailsService,
                                tokenRevocationStore, authenticationEntryPoint),
                        UsernamePasswordAuthenticationFilter.class
                )
                .build();
    }
}
