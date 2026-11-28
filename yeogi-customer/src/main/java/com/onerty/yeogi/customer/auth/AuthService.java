package com.onerty.yeogi.customer.auth;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.identity.token.VerifiedToken;
import com.onerty.yeogi.common.user.User;
import com.onerty.yeogi.customer.auth.dto.LoginRequest;
import com.onerty.yeogi.customer.auth.dto.LoginResponse;
import com.onerty.yeogi.customer.auth.dto.TokenRefreshRequest;
import com.onerty.yeogi.customer.auth.dto.TokenRefreshResponse;
import com.onerty.yeogi.customer.user.UserMapper;
import com.onerty.yeogi.customer.user.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final JwtTokenProvider jwtTokenProvider;
    private final StringRedisTemplate redisTemplate;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    @Autowired
    public AuthService(UserRepository userRepository, JwtTokenProvider jwtTokenProvider,
                       StringRedisTemplate redisTemplate, PasswordEncoder passwordEncoder, ObjectProvider<Clock> clock) {
        this(userRepository, jwtTokenProvider, redisTemplate, passwordEncoder, clock.getIfAvailable(Clock::systemUTC));
    }

    public AuthService(UserRepository userRepository, JwtTokenProvider jwtTokenProvider,
                       StringRedisTemplate redisTemplate, PasswordEncoder passwordEncoder) {
        this(userRepository, jwtTokenProvider, redisTemplate, passwordEncoder, Clock.systemUTC());
    }

    AuthService(UserRepository userRepository, JwtTokenProvider jwtTokenProvider,
                StringRedisTemplate redisTemplate, PasswordEncoder passwordEncoder, Clock clock) {
        this.userRepository = userRepository;
        this.jwtTokenProvider = jwtTokenProvider;
        this.redisTemplate = redisTemplate;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    public LoginResponse login(LoginRequest request) {
        User user = userRepository.findByUserIdentifier(request.email())
                .orElseThrow(() -> new YeogiException(ErrorType.USER_NOT_FOUND));

        if (request.password() == null || !passwordEncoder.matches(request.password(), user.getUserPassword())) {
            throw new YeogiException(ErrorType.INVALID_PASSWORD);
        }

        String accessToken = jwtTokenProvider.generateAccessToken(UserMapper.toJwtPayload(user));
        String refreshToken = jwtTokenProvider.generateRefreshToken(UserMapper.toJwtPayload(user));

        return LoginResponse.of(accessToken, refreshToken, user);
    }

    public TokenRefreshResponse refreshToken(TokenRefreshRequest request) {
        String refreshToken = request.refreshToken();

        VerifiedToken verified = jwtTokenProvider.verifyRefresh(refreshToken)
                .orElseThrow(() -> new YeogiException(ErrorType.INVALID_REFRESH_TOKEN));

        if (Boolean.TRUE.equals(redisTemplate.hasKey(refreshToken))) {
            throw new YeogiException(ErrorType.LOGGED_OUT_TOKEN);
        }

        // sub는 users.user_id입니다(U3 BR2.2).
        User user = userRepository.findById(Long.valueOf(verified.subject()))
                .orElseThrow(() -> new YeogiException(ErrorType.USER_NOT_FOUND));

        String newAccessToken = jwtTokenProvider.generateAccessToken(UserMapper.toJwtPayload(user));
        return new TokenRefreshResponse(newAccessToken);
    }

    public void logout(String accessToken) {
        VerifiedToken verified = jwtTokenProvider.verifyAccess(accessToken)
                .orElseThrow(() -> new YeogiException(ErrorType.INVALID_ACCESS_TOKEN));

        // 남은 유효 시간만큼 블랙리스트에 둡니다(기존 동작). 검증을 통과했으므로 남은 시간은 양수입니다.
        long remaining = Duration.between(clock.instant(), verified.expiresAt()).toMillis();
        redisTemplate.opsForValue().set(accessToken, "BLACKLISTED", Math.max(remaining, 1), TimeUnit.MILLISECONDS);
    }
}
