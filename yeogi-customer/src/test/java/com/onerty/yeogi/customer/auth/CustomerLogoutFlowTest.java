package com.onerty.yeogi.customer.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * #18 로그아웃 뒤 접근·갱신 토큰 거부(기준선 CA4). 실제 MySQL 검증 스키마와 Redis가 필요합니다.
 * 테스트가 만든 Redis 키만 지웁니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CustomerLogoutFlowTest {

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
    private StringRedisTemplate redis;
    @Autowired
    private TokenIssuer issuer;

    private final List<String> createdKeys = new ArrayList<>();
    private User alice;
    private User bob;

    @BeforeEach
    void createUsers() {
        alice = newUser();
        bob = newUser();
        createdKeys.add(TokenRevocationStore.REFRESH_CUTOFF_PREFIX + alice.getUserId());
        createdKeys.add(TokenRevocationStore.REFRESH_CUTOFF_PREFIX + bob.getUserId());
    }

    @AfterEach
    void cleanRedis() {
        redis.delete(createdKeys);
    }

    private User newUser() {
        return users.saveAndFlush(User.builder().userType(0).nickname("o" + UUID.randomUUID().toString().substring(0, 6))
                .userIdentifier(UUID.randomUUID() + "@logout.test").userPassword(passwordEncoder.encode(PASSWORD)).build());
    }

    private JsonNode login(User user) throws Exception {
        MvcResult result = mvc.perform(post(TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", user.getUserIdentifier(), "password", PASSWORD))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
        createdKeys.add(data.get("accessToken").asText());
        return data;
    }

    private MvcResult logout(String token) throws Exception {
        return mvc.perform(delete(TOKEN).header("Authorization", "Bearer " + token)).andReturn();
    }

    private int me(String token) throws Exception {
        return mvc.perform(get(ME).header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus();
    }

    private MvcResult refresh(String refreshToken) throws Exception {
        return mvc.perform(patch(TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken)))).andReturn();
    }

    private String code(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("meta").get("code").asText();
    }

    @Test
    void logoutRejectsThatAccessTokenAndRefreshToken() throws Exception {
        JsonNode session = login(alice);
        String at = session.get("accessToken").asText();
        String rt = session.get("refreshToken").asText();
        assertThat(me(at)).isEqualTo(200);

        assertThat(logout(at).getResponse().getStatus()).isEqualTo(200);
        assertThat(redis.opsForValue().get(at)).isEqualTo("BLACKLISTED");

        MvcResult meAfter = mvc.perform(get(ME).header("Authorization", "Bearer " + at)).andReturn();
        assertThat(meAfter.getResponse().getStatus()).isEqualTo(401);
        assertThat(code(meAfter)).isEqualTo("b0007");

        MvcResult refreshAfter = refresh(rt);
        assertThat(refreshAfter.getResponse().getStatus()).isEqualTo(401);
        assertThat(code(refreshAfter)).isEqualTo("b0007");
    }

    @Test
    void secondLogoutWithSameTokenIsRejected() throws Exception {
        String at = login(alice).get("accessToken").asText();
        assertThat(logout(at).getResponse().getStatus()).isEqualTo(200);
        MvcResult again = logout(at);
        assertThat(again.getResponse().getStatus()).isEqualTo(401);
        assertThat(code(again)).isEqualTo("b0007");
    }

    @Test
    void otherUsersTokensKeepWorking() throws Exception {
        JsonNode a = login(alice);
        JsonNode b = login(bob);
        assertThat(logout(a.get("accessToken").asText()).getResponse().getStatus()).isEqualTo(200);

        assertThat(me(b.get("accessToken").asText())).isEqualTo(200);
        MvcResult refreshed = refresh(b.get("refreshToken").asText());
        assertThat(refreshed.getResponse().getStatus()).isEqualTo(200);
        String newAccess = objectMapper.readTree(refreshed.getResponse().getContentAsString())
                .get("data").get("refreshToken").asText();
        assertThat(me(newAccess)).isEqualTo(200);
    }

    @Test
    void blacklistAndCutoffExpireWithTokenLifetimes() throws Exception {
        String at = login(alice).get("accessToken").asText();
        assertThat(logout(at).getResponse().getStatus()).isEqualTo(200);

        Long accessTtl = redis.getExpire(at, TimeUnit.SECONDS);
        assertThat(accessTtl).isPositive().isLessThanOrEqualTo(TokenIssuer.ACCESS_TOKEN_LIFETIME.toSeconds());
        Long cutoffTtl = redis.getExpire(TokenRevocationStore.REFRESH_CUTOFF_PREFIX + alice.getUserId(), TimeUnit.SECONDS);
        assertThat(cutoffTtl).isPositive().isLessThanOrEqualTo(TokenIssuer.REFRESH_TOKEN_LIFETIME.toSeconds());
    }

    @Test
    void logoutWithRefreshOrInvalidTokenDoesNotRevokeAnything() throws Exception {
        JsonNode session = login(alice);
        assertThat(logout(session.get("refreshToken").asText()).getResponse().getStatus()).isEqualTo(401);
        assertThat(logout("not-a-jwt").getResponse().getStatus()).isEqualTo(401);
        assertThat(logout(issuer.issueAccess(TokenType.HOST, alice.getUserId(), 1L)).getResponse().getStatus()).isEqualTo(401);

        assertThat(me(session.get("accessToken").asText())).isEqualTo(200);
        assertThat(refresh(session.get("refreshToken").asText()).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void blacklistIsCheckedOnlyOnCustomerPaths() throws Exception {
        String at = login(alice).get("accessToken").asText();
        assertThat(logout(at).getResponse().getStatus()).isEqualTo(200);
        // 회원 경로가 아닌 공개 API는 인증 필터를 거치지 않으므로 그대로 동작합니다.
        int status = mvc.perform(get("/api/rooms/page").header("Authorization", "Bearer " + at))
                .andReturn().getResponse().getStatus();
        assertThat(status).isNotEqualTo(401);
    }
}
