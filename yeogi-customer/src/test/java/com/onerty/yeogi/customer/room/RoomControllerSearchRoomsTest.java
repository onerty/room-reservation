package com.onerty.yeogi.customer.room;

import com.onerty.yeogi.common.exception.GlobalExceptionHandler;
import com.onerty.yeogi.customer.room.dto.SearchAccommodationRoomRequest;
import com.onerty.yeogi.customer.room.dto.SearchAccommodationRoomResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/rooms/{accommodationId}/rooms 의 요청 바인딩과 조건 검증(#20).
 * 실제 MVC 바인딩(@ModelAttribute + 경로 변수)을 거치고, 서비스는 목으로 둡니다.
 */
class RoomControllerSearchRoomsTest {

    private RoomService roomService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        roomService = mock(RoomService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new RoomController(roomService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void bindsPathVariableAndQueryParametersIntoRequest() throws Exception {
        when(roomService.searchAvailableRoomsByAccommodation(any()))
                .thenReturn(List.of(new SearchAccommodationRoomResponse("디럭스", 2, 100000, "오션뷰")));

        mockMvc.perform(get("/api/rooms/7/rooms")
                        .param("checkIn", "2026-12-01").param("checkOut", "2026-12-03").param("guestCount", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].price").value(100000));

        verify(roomService).searchAvailableRoomsByAccommodation(new SearchAccommodationRoomRequest(
                7L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3), 2));
    }

    @Test
    void oneNightStayIsAccepted() throws Exception {
        when(roomService.searchAvailableRoomsByAccommodation(any())).thenReturn(List.of());

        mockMvc.perform(get("/api/rooms/7/rooms")
                        .param("checkIn", "2026-12-01").param("checkOut", "2026-12-02").param("guestCount", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        verify(roomService).searchAvailableRoomsByAccommodation(new SearchAccommodationRoomRequest(
                7L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2), 1));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "checkIn=2026-12-01&checkOut=2026-12-01&guestCount=2", // 0박
            "checkIn=2026-12-03&checkOut=2026-12-01&guestCount=2", // 체크아웃이 체크인보다 앞
            "checkIn=2026-12-01&checkOut=2026-12-03&guestCount=0", // 인원 0
            "checkIn=2026-12-01&checkOut=2026-12-03",              // 인원 없음
            "checkOut=2026-12-03&guestCount=2",                    // 체크인 없음
            "checkIn=2026-12-01&guestCount=2"                      // 체크아웃 없음
    })
    void rejectsInvalidConditionWith400(String query) throws Exception {
        mockMvc.perform(get("/api/rooms/7/rooms?" + query))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.meta.code").value("r0005"));

        verifyNoInteractions(roomService);
    }
}
