package com.onerty.yeogi.customer.room;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.GlobalExceptionHandler;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.customer.room.dto.SearchAccommodationRequest;
import com.onerty.yeogi.customer.room.dto.SearchAccommodationResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/rooms/page·/scroll 숙소 검색 조건 검증(#50). 실제 MVC 바인딩을 거치고 서비스는 목으로 둡니다.
 * 조건이 틀리면 서비스(검색 쿼리)까지 가지 않고 400(r0005)입니다.
 */
class RoomControllerSearchAccommodationsTest {

    private static final String VALID = "location=seoul&checkIn=2026-12-01&checkOut=2026-12-03&guestCount=2";
    private static final SearchAccommodationRequest VALID_REQUEST =
            new SearchAccommodationRequest("seoul", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3), 2);

    private RoomService roomService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        roomService = mock(RoomService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new RoomController(roomService))
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void validPageSearchReachesService() throws Exception {
        when(roomService.searchAccommodationsPage(any(), any()))
                .thenReturn(new PageImpl<>(List.of(new SearchAccommodationResponse("b", "seoul", 50000)), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/rooms/page?" + VALID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].lowestPrice").value(50000));

        verify(roomService).searchAccommodationsPage(eq(VALID_REQUEST), any(Pageable.class));
    }

    @Test
    void validScrollSearchReachesService() throws Exception {
        when(roomService.searchAccommodationsCursor(any(), any(), anyInt())).thenReturn(List.of());

        mockMvc.perform(get("/api/rooms/scroll?" + VALID)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        verify(roomService).searchAccommodationsCursor(eq(VALID_REQUEST), isNull(), eq(10));
    }

    @Test
    void oneNightStayForOneGuestIsAccepted() throws Exception {
        when(roomService.searchAccommodationsCursor(any(), any(), anyInt())).thenReturn(List.of());

        mockMvc.perform(get("/api/rooms/scroll?location=seoul&checkIn=2026-12-01&checkOut=2026-12-02&guestCount=1&lastId=5"))
                .andExpect(status().isOk());

        verify(roomService).searchAccommodationsCursor(
                eq(new SearchAccommodationRequest("seoul", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2), 1)),
                eq(5L), eq(10));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "checkIn=2026-12-01&checkOut=2026-12-03&guestCount=2",                 // 지역 없음
            "location=&checkIn=2026-12-01&checkOut=2026-12-03&guestCount=2",       // 지역 빈 값
            "location=seoul&checkOut=2026-12-03&guestCount=2",                     // 체크인 없음
            "location=seoul&checkIn=2026-12-01&guestCount=2",                      // 체크아웃 없음
            "location=seoul&guestCount=2",                                         // 날짜 둘 다 없음
            "location=seoul&checkIn=2026-12-01&checkOut=2026-12-03",               // 인원 없음
            "location=seoul&checkIn=2026-12-01&checkOut=2026-12-01&guestCount=2",  // 0박(같은 날)
            "location=seoul&checkIn=2026-12-03&checkOut=2026-12-01&guestCount=2",  // 체크아웃이 체크인보다 앞
            "location=seoul&checkIn=2026-12-01&checkOut=2026-12-03&guestCount=0",  // 인원 0
            "location=seoul&checkIn=2026-12-01&checkOut=2026-12-03&guestCount=-1", // 인원 음수
            ""                                                                     // 조건 없음
    })
    void invalidConditionIs400ForPageAndScroll(String query) throws Exception {
        for (String path : List.of("/api/rooms/page", "/api/rooms/scroll")) {
            mockMvc.perform(get(path + "?" + query))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.meta.code").value("r0005"));
        }
        verifyNoInteractions(roomService);
    }

    @Test
    void blankLocationIs400() throws Exception {
        for (String path : List.of("/api/rooms/page", "/api/rooms/scroll")) {
            mockMvc.perform(get(path).param("location", "  ").param("checkIn", "2026-12-01")
                            .param("checkOut", "2026-12-03").param("guestCount", "2"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.meta.code").value("r0005"));
        }
        verifyNoInteractions(roomService);
    }

    @Test
    void malformedValuesStayFormatErrors() throws Exception {
        // 형식 오류는 #49의 공통 처리(c0001), 형식은 맞고 조건이 틀리면 r0005입니다.
        mockMvc.perform(get("/api/rooms/page?location=seoul&checkIn=12/01&checkOut=2026-12-03&guestCount=2"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.meta.code").value("c0001"));
        mockMvc.perform(get("/api/rooms/scroll?location=seoul&checkIn=2026-12-01&checkOut=2026-12-03&guestCount=two"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.meta.code").value("c0001"));
        verifyNoInteractions(roomService);
    }

    @Test
    void checkAcceptsValidRequestAndRejectsEachMissingField() {
        assertThatCode(VALID_REQUEST::check).doesNotThrowAnyException();
        assertThat(List.of(
                new SearchAccommodationRequest(null, VALID_REQUEST.checkIn(), VALID_REQUEST.checkOut(), 2),
                new SearchAccommodationRequest("seoul", null, VALID_REQUEST.checkOut(), 2),
                new SearchAccommodationRequest("seoul", VALID_REQUEST.checkIn(), null, 2),
                new SearchAccommodationRequest("seoul", VALID_REQUEST.checkIn(), VALID_REQUEST.checkOut(), null)))
                .allSatisfy(request -> assertThatThrownBy(request::check)
                        .isInstanceOfSatisfying(YeogiException.class,
                                e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.ROOM_SEARCH_INVALID_CONDITION)));
    }
}
