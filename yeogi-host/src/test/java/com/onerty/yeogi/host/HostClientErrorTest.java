package com.onerty.yeogi.host;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #57 yeogi-host 실제 컨텍스트에서 405·415·없는 경로 404. 로그인의 읽을 수 없는 본문 처리(401 b0008)와 #49의 400은 그대로.
 * 실제 MySQL 검증 스키마가 필요합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class HostClientErrorTest {

    @Autowired
    private MockMvc mvc;

    private static ResultActions assertError(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.meta.code").value(code));
    }

    @Test
    void unsupportedMethodIs405WithAllowHeader() throws Exception {
        assertError(mvc.perform(get("/api/v1/host/auth/login")), 405, "c0002")
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("POST")));
        assertError(mvc.perform(put("/api/rooms/accommodation")), 405, "c0002");
    }

    @Test
    void unsupportedMediaTypeIs415() throws Exception {
        assertError(mvc.perform(post("/api/rooms/accommodation").contentType(MediaType.TEXT_PLAIN).content("x")), 415, "c0003")
                .andExpect(header().string(HttpHeaders.ACCEPT, containsString("application/json")));
        // 로그인도 Content-Type이 틀리면 415입니다(이전 500). 본문 읽기 실패(401 b0008)와는 다른 단계의 오류입니다.
        assertError(mvc.perform(post("/api/v1/host/auth/login").contentType(MediaType.TEXT_PLAIN).content("x")), 415, "c0003");
    }

    @Test
    void unknownPathIs404() throws Exception {
        assertError(mvc.perform(get("/api/rooms/unknown")), 404, "c0004");
        assertError(mvc.perform(get("/no-such-page")), 404, "c0004");
    }

    @Test
    void existingHandlingIsUnchanged() throws Exception {
        assertError(mvc.perform(post("/api/v1/host/auth/login").contentType(MediaType.APPLICATION_JSON).content("{")), 401, "b0008");
        assertError(mvc.perform(post("/api/rooms/accommodation").contentType(MediaType.APPLICATION_JSON).content("{")), 400, "c0001");
    }
}
