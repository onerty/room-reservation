package com.onerty.yeogi.customer;

import com.onerty.yeogi.common.exception.GlobalExceptionHandler;
import com.onerty.yeogi.customer.auth.AuthController;
import com.onerty.yeogi.customer.auth.AuthService;
import com.onerty.yeogi.customer.room.RoomController;
import com.onerty.yeogi.customer.room.RoomService;
import com.onerty.yeogi.customer.user.UserController;
import com.onerty.yeogi.customer.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #49 고객 API의 잘못된 형식 요청(숫자 아닌 id, 날짜 형식 오류, 깨진 JSON, 필수 헤더 누락)은 500이 아니라 400(c0001).
 * 예약·결제 경로는 U4·U5가 바꾸므로 공통 처리기 시험(yeogi-common)에 맡깁니다. 실제 컨트롤러 바인딩을 거치고 서비스는 목으로 두며, 형식 오류면 서비스까지 가지 않음을 확인합니다.
 */
class CustomerRequestFormatTest {

    private static final String DATES = "checkIn=2026-12-01&checkOut=2026-12-02&guestCount=2";

    private RoomService roomService;
    private UserService userService;
    private AuthService authService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        roomService = mock(RoomService.class);
        userService = mock(UserService.class);
        authService = mock(AuthService.class);
        mvc = MockMvcBuilders.standaloneSetup(new RoomController(roomService), new UserController(userService),
                        new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static void assertFormatError(ResultActions result) throws Exception {
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.meta.code").value("c0001"));
    }

    @Test
    void wellFormedSearchStillReachesService() throws Exception {
        perform(get("/api/rooms/1/rooms?" + DATES)).andExpect(status().isOk());
        perform(get("/api/rooms/scroll?location=seoul&" + DATES + "&lastId=3&size=5")).andExpect(status().isOk());
    }

    @Test
    void nonNumericAccommodationIdIs400() throws Exception {
        assertFormatError(perform(get("/api/rooms/abc/rooms?" + DATES)));
        assertFormatError(perform(get("/api/rooms/1.5/rooms?" + DATES)));
        verifyNoInteractions(roomService);
    }

    @Test
    void malformedDatesInSearchAre400() throws Exception {
        assertFormatError(perform(get("/api/rooms/1/rooms?checkIn=2026/12/01&checkOut=2026-12-02&guestCount=2")));
        assertFormatError(perform(get("/api/rooms/1/rooms?checkIn=2026-12-01&checkOut=2026-12-32&guestCount=2")));
        assertFormatError(perform(get("/api/rooms/1/rooms?" + DATES.replace("guestCount=2", "guestCount=two"))));
        assertFormatError(perform(get("/api/rooms/page?location=seoul&checkIn=tomorrow&checkOut=2026-12-02&guestCount=2")));
        assertFormatError(perform(get("/api/rooms/scroll?location=seoul&" + DATES + "&lastId=last")));
        assertFormatError(perform(get("/api/rooms/scroll?location=seoul&" + DATES + "&size=ten")));
        verifyNoInteractions(roomService);
    }

    @Test
    void malformedJsonBodiesAre400() throws Exception {
        assertFormatError(perform(json(post("/api/users/signup"), "{\"email\":")));
        assertFormatError(perform(json(post("/api/users/v1/phone/certification"), "{\"phoneNumber\":"))); // #48에서 남긴 경우
        assertFormatError(perform(json(post("/api/users/v1/auth/token"), "not-json")));
        assertFormatError(perform(json(post("/api/users/v1/auth/token"), "{\"email\":1,\"password\":[")));
        verifyNoInteractions(userService, authService);
    }

    @Test
    void logoutWithoutAuthorizationHeaderIs400() throws Exception {
        assertFormatError(perform(delete("/api/users/v1/auth/token")));
        verifyNoInteractions(authService);
    }

    @Test
    void serviceErrorsAreNotTurnedInto400() throws Exception {
        org.mockito.Mockito.when(roomService.searchAvailableRoomsByAccommodation(any()))
                .thenThrow(new IllegalStateException("db down"));
        perform(get("/api/rooms/1/rooms?" + DATES)).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.meta.code").value("common"));
    }
}
