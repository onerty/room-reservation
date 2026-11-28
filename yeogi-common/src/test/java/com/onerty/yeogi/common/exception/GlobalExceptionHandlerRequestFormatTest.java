package com.onerty.yeogi.common.exception;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #49 요청 형식 오류는 400(c0001), WARN 로그. YeogiException과 그 밖의 500은 그대로. */
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerRequestFormatTest {

    record Condition(Long id, LocalDate date) {
    }

    record Body(Long id, LocalDate date) {
    }

    @RestController
    static class ProbeController {
        @GetMapping("/probe/{id}")
        String path(@PathVariable Long id) {
            return "path " + id;
        }

        @GetMapping("/probe/query")
        String query(@RequestParam LocalDate date, @RequestParam(required = false) Integer count) {
            return "query " + date + " " + count;
        }

        @GetMapping("/probe/model")
        String model(@ModelAttribute Condition condition) {
            return "model " + condition.id() + " " + condition.date();
        }

        @GetMapping("/probe/header")
        String header(@RequestHeader("X-Token") String token) {
            return "header";
        }

        @PostMapping("/probe/body")
        String body(@RequestBody Body body) {
            return "body " + body.id() + " " + body.date();
        }

        @GetMapping("/probe/yeogi")
        String yeogi() {
            throw new YeogiException(ErrorType.TERM_MISSING_FIELD);
        }

        @GetMapping("/probe/boom")
        String boom() {
            throw new IllegalStateException("boom");
        }
    }

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private static void assertFormatError(ResultActions result) throws Exception {
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400))
                .andExpect(jsonPath("$.meta.code").value("c0001"))
                .andExpect(jsonPath("$.message").value("요청 형식이 올바르지 않습니다"));
    }

    @Test
    void wellFormedRequestsStillSucceed() throws Exception {
        mvc.perform(get("/probe/7")).andExpect(status().isOk()).andExpect(content().string("path 7"));
        mvc.perform(get("/probe/query").param("date", "2026-12-01")).andExpect(content().string("query 2026-12-01 null"));
        mvc.perform(get("/probe/model").param("id", "3").param("date", "2026-12-01"))
                .andExpect(content().string("model 3 2026-12-01"));
        mvc.perform(get("/probe/header").header("X-Token", "t")).andExpect(status().isOk());
        mvc.perform(post("/probe/body").contentType(MediaType.APPLICATION_JSON).content("{\"id\":1,\"date\":\"2026-12-01\"}"))
                .andExpect(content().string("body 1 2026-12-01"));
    }

    @Test
    void pathAndQueryTypeMismatchIs400() throws Exception {
        assertFormatError(mvc.perform(get("/probe/abc")));
        assertFormatError(mvc.perform(get("/probe/99999999999999999999"))); // Long 범위 초과
        assertFormatError(mvc.perform(get("/probe/query").param("date", "2026/12/01")));
        assertFormatError(mvc.perform(get("/probe/query").param("date", "2026-02-30"))); // 없는 날짜
        assertFormatError(mvc.perform(get("/probe/query").param("date", "2026-12-01").param("count", "1.5")));
    }

    @Test
    void modelAttributeBindingFailureIs400() throws Exception {
        assertFormatError(mvc.perform(get("/probe/model").param("id", "x").param("date", "2026-12-01")));
        assertFormatError(mvc.perform(get("/probe/model").param("id", "1").param("date", "tomorrow")));
    }

    @Test
    void missingRequiredParameterOrHeaderIs400() throws Exception {
        assertFormatError(mvc.perform(get("/probe/query")));
        assertFormatError(mvc.perform(get("/probe/header")));
    }

    @Test
    void unreadableBodyIs400() throws Exception {
        assertFormatError(mvc.perform(post("/probe/body").contentType(MediaType.APPLICATION_JSON).content("{\"id\":")));
        assertFormatError(mvc.perform(post("/probe/body").contentType(MediaType.APPLICATION_JSON).content("{\"id\":\"one\"}")));
        assertFormatError(mvc.perform(post("/probe/body").contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"2026-13-01\"}")));
        assertFormatError(mvc.perform(post("/probe/body").contentType(MediaType.APPLICATION_JSON))); // 본문 없음
    }

    @Test
    void formatErrorsAreLoggedAsWarnWithoutEchoingInputInResponse(CapturedOutput output) throws Exception {
        String body = mvc.perform(get("/probe/query").param("date", "<script>")).andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("<script>");
        assertThat(output).contains("WARN").contains("[RequestFormat]").doesNotContain("[Unhandled Exception]");
    }

    @Test
    void yeogiExceptionAndOtherExceptionsKeepTheirStatus(CapturedOutput output) throws Exception {
        mvc.perform(get("/probe/yeogi")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.meta.code").value("t0003"));
        mvc.perform(get("/probe/boom")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.meta.code").value("common"));
        assertThat(output).contains("ERROR").contains("[Unhandled Exception]");
    }
}
