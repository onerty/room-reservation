package com.onerty.yeogi.customer.room;

import com.onerty.yeogi.customer.room.dto.SearchAccommodationRoomRequest;
import com.onerty.yeogi.customer.room.dto.SearchAccommodationRoomResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * 숙소의 예약 가능 객실 유형 조회 쿼리(#20). 검증용 스키마에 데이터를 넣고 테스트마다 롤백합니다.
 */
@SpringBootTest
@Transactional
class RoomServiceSearchRoomsTest {

    private static final LocalDate D1 = LocalDate.of(2030, 1, 10);

    @Autowired
    private RoomService roomService;

    @Autowired
    private JdbcTemplate jdbc;

    private long accommodationId;
    private long otherAccommodationId;

    @BeforeEach
    void seed() {
        jdbc.update("INSERT INTO host (host_id, business_name, business_contact) VALUES (990020, 'b20-host', '010')");
        accommodationId = insertAccommodation("b20-acc");
        otherAccommodationId = insertAccommodation("b20-other");

        long cheap = insertRoomType(accommodationId, "standard", 2, 50000);     // 2박 모두 재고 있음
        long suite = insertRoomType(accommodationId, "suite", 4, 120000);       // 2박 모두 재고 있음
        long small = insertRoomType(accommodationId, "single", 1, 30000);       // 인원 부족
        long gap = insertRoomType(accommodationId, "gap", 2, 40000);            // 둘째 날 재고 0
        long other = insertRoomType(otherAccommodationId, "other", 2, 10000);   // 다른 숙소

        for (long id : List.of(cheap, suite, small, other)) {
            insertStock(id, D1, 1);
            insertStock(id, D1.plusDays(1), 1);
        }
        insertStock(gap, D1, 1);
        insertStock(gap, D1.plusDays(1), 0);
    }

    @Test
    void returnsRoomTypesAvailableForEveryNightOrderedByPrice() {
        List<SearchAccommodationRoomResponse> result = roomService.searchAvailableRoomsByAccommodation(
                new SearchAccommodationRoomRequest(accommodationId, D1, D1.plusDays(2), 2));

        assertThat(result).extracting(SearchAccommodationRoomResponse::roomName, SearchAccommodationRoomResponse::price)
                .containsExactly(
                        tuple("standard", 100000),
                        tuple("suite", 240000));
    }

    @Test
    void oneNightIncludesRoomTypeThatIsSoldOutOnlyOnTheNextNight() {
        List<SearchAccommodationRoomResponse> result = roomService.searchAvailableRoomsByAccommodation(
                new SearchAccommodationRoomRequest(accommodationId, D1, D1.plusDays(1), 2));

        assertThat(result).extracting(SearchAccommodationRoomResponse::roomName)
                .containsExactly("gap", "standard", "suite");
    }

    @Test
    void returnsEmptyWhenNoStockExistsForTheDates() {
        assertThat(roomService.searchAvailableRoomsByAccommodation(
                new SearchAccommodationRoomRequest(accommodationId, D1.plusDays(5), D1.plusDays(7), 2))).isEmpty();
    }

    @Test
    void returnsEmptyForUnknownAccommodation() {
        assertThat(roomService.searchAvailableRoomsByAccommodation(
                new SearchAccommodationRoomRequest(-1L, D1, D1.plusDays(2), 2))).isEmpty();
    }

    private long insertAccommodation(String name) {
        jdbc.update("INSERT INTO accommodation (location, name, host_id) VALUES ('seoul', ?, 990020)", name);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private long insertRoomType(long accommodation, String name, int capacity, int price) {
        jdbc.update("INSERT INTO room_type (capacity, description, name, price_per_night, accommodation_id) VALUES (?, 't', ?, ?, ?)",
                capacity, name, price, accommodation);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private void insertStock(long roomType, LocalDate date, int stock) {
        jdbc.update("INSERT INTO room_type_stock (date, room_type_id, stock) VALUES (?, ?, ?)", date, roomType, stock);
    }
}
