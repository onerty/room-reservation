package com.onerty.yeogi.customer.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import com.onerty.yeogi.common.user.User;
import com.onerty.yeogi.customer.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 고객 토큰 흐름(BR2.2~BR2.4, NFR6.5, NFR8.1, NFR8.2). 실제 MySQL 검증 스키마와 Redis가 필요합니다.
 * 응답 형식(#17)과 경로는 그대로이고, 토큰만 공통 RS256(sub=user_id)으로 바뀝니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CustomerTokenFlowTest {

    private static final String TOKEN = "/api/users/v1/auth/token";
    private static final String ME = "/api/users/v1/auth/me";
    private static final String PASSWORD = "Passw0rd!";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TokenIssuer issuer;

    @Autowired
    private StringRedisTemplate redis;

    private final List<String> createdKeys = new ArrayList<>();
    private User user;

    @BeforeEach
    void createUser() {
        user = users.saveAndFlush(User.builder().userType(0).nickname("u" + UUID.randomUUID().toString().substring(0, 6))
                .userIdentifier(UUID.randomUUID() + "@flow.test").userPassword(passwordEncoder.encode(PASSWORD)).build());
    }

    @AfterEach
    void cleanRedis() {
        if (!createdKeys.isEmpty()) {
            redis.delete(createdKeys);
        }
    }

    private JsonNode login() throws Exception {
        MvcResult result = mvc.perform(post(TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", user.getUserIdentifier(), "password", PASSWORD))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private int me(String token) throws Exception {
        return mvc.perform(get(ME).header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus();
    }

    @Test
    void loginIssuesCustomerAndRefreshTokensKeepingResponseShape() throws Exception {
        JsonNode data = login();
        assertThat(data.has("accessToken")).isTrue();
        assertThat(data.get("user").get("userId").asLong()).isEqualTo(user.getUserId());
        var access = SignedJWT.parse(data.get("accessToken").asText());
        assertThat(access.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.RS256);
        assertThat(access.getJWTClaimsSet().getSubject()).isEqualTo(user.getUserId().toString());
        assertThat(access.getJWTClaimsSet().getStringClaim("typ")).isEqualTo("CUSTOMER");
        assertThat(SignedJWT.parse(data.get("refreshToken").asText()).getJWTClaimsSet().getStringClaim("typ"))
                .isEqualTo("REFRESH");
    }

    @Test
    void accessTokenAuthenticatesMeAndOtherTokensDoNot() throws Exception {
        JsonNode data = login();
        MvcResult ok = mvc.perform(get(ME).header("Authorization", "Bearer " + data.get("accessToken").asText()))
                .andReturn();
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        assertThat(ok.getResponse().getContentAsString()).contains(user.getUserIdentifier());
        // 갱신 토큰, HOST 토큰은 고객 인증이 되지 않습니다(인증 없는 /me의 500은 #19 범위라 상태 값만 200이 아님을 확인).
        assertThat(me(data.get("refreshToken").asText())).isNotEqualTo(200);
        assertThat(me(issuer.issueAccess(TokenType.HOST, user.getUserId(), 1L))).isNotEqualTo(200);
    }

    @Test
    void legacyHs512TokenIsNotAccepted() throws Exception {
        SignedJWT legacy = new SignedJWT(new JWSHeader(JWSAlgorithm.HS512), new JWTClaimsSet.Builder()
                .subject(user.getUserIdentifier()).expirationTime(new Date(System.currentTimeMillis() + 60_000)).build());
        legacy.sign(new MACSigner("TEMP_SECRET_KEY-padded-to-64-bytes-for-hs512-signing-in-this-test".getBytes()));
        assertThat(me(legacy.serialize())).isNotEqualTo(200);
    }

    @Test
    void refreshAcceptsOnlyRefreshTokenAndReadsUserById() throws Exception {
        JsonNode data = login();
        MvcResult refreshed = mvc.perform(patch(TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("refreshToken", data.get("refreshToken").asText()))))
                .andReturn();
        assertThat(refreshed.getResponse().getStatus()).isEqualTo(200);
        String newAccess = objectMapper.readTree(refreshed.getResponse().getContentAsString())
                .get("data").get("refreshToken").asText();
        assertThat(SignedJWT.parse(newAccess).getJWTClaimsSet().getStringClaim("typ")).isEqualTo("CUSTOMER");
        assertThat(me(newAccess)).isEqualTo(200);

        MvcResult wrongType = mvc.perform(patch(TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("refreshToken", data.get("accessToken").asText()))))
                .andReturn();
        assertThat(wrongType.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void logoutVerifiesAccessTokenAndBlacklistsIt() throws Exception {
        JsonNode data = login();
        // 로그아웃이 만드는 Redis 키(접근 토큰 블랙리스트, 회원별 로그아웃 시각)는 이 시험이 지웁니다(#51).
        createdKeys.add(data.get("accessToken").asText());
        createdKeys.add(TokenRevocationStore.REFRESH_CUTOFF_PREFIX + user.getUserId());
        assertThat(mvc.perform(delete(TOKEN).header("Authorization", "Bearer " + data.get("accessToken").asText()))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(delete(TOKEN).header("Authorization", "Bearer " + data.get("refreshToken").asText()))
                .andReturn().getResponse().getStatus()).isEqualTo(401);
    }
}
