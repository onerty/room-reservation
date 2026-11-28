package com.onerty.yeogi.host;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #49 공통 처리기의 요청 형식 오류 400(c0001)이 yeogi- 적용되고, 로그인 컨트롤러가 따로 둔
 * 읽을 수 없는 본문 처리(401 b0008, NFR6.4)는 그대로 먼저 적용되는지 확인합니다. 실제 MySQL 검증 스키마가 필요합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class HostRequestFormatTest {

    @Autowired
    private MockMvc mvc;

    private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        var json = request.contentType(MediaType.APPLICATION_JSON);
        return mvc.perform(body == null ? json : json.content(body));
    }

    private static void assertFormatError(ResultActions result) throws Exception {
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.meta.code").value("c0001"))
                .andExpect(jsonPath("$.message").value("요청 형식이 올바르지 않습니다"));
    }

    private static void assertLoginRejected(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.meta.code").value("b0008"));
    }

    @Test
    void malformedJsonBodyIs400() throws Exception {
        assertFormatError(send(post("/api/rooms/accommodation"), "{\"name\":"));
        assertFormatError(send(post("/api/rooms/accommodation"), "[1,"));
        assertFormatError(send(post("/api/rooms/accommodation"), null)); // 본문 없음
    }

    @Test
    void wrongJsonValueTypeIs400() throws Exception {
        assertFormatError(send(post("/api/rooms/accommodation"), "{\"hostId\":\"one\"}"));
        assertFormatError(send(post("/api/rooms/accommodation"), "{\"hostId\":1,\"roomTypes\":\"std\"}"));
    }

    @Test
    void wellFormedRequestForMissingHostKeepsDomainError() throws Exception {
        // 형식은 맞고 값이 틀린 요청은 기존 도메인 오류 그대로(기준선 HO2: 없는 호스트 404 h0001)
        send(post("/api/rooms/accommodation"), "{\"name\":\"n\",\"location\":\"seoul\",\"hostId\":999999999,\"roomTypes\":[]}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.meta.code").value("h0001"));
    }

    @Test
    void loginKeepsItsOwnUnreadableBodyHandling() throws Exception {
        assertLoginRejected(send(post("/api/v1/host/auth/login"), "{\"loginId\":"));
        assertLoginRejected(send(post("/api/v1/host/auth/login"), "not-json"));
        assertLoginRejected(send(post("/api/v1/host/auth/login"), null));
    }
}
