package com.onerty.yeogi.batch.room;

import com.onerty.yeogi.common.room.Room;
import com.onerty.yeogi.common.room.RoomType;
import com.onerty.yeogi.common.room.enums.RoomStatus;
import org.springframework.batch.item.ItemReader;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * 대상 월의 날짜별 객실(Room)을 만듭니다. 객실 유형마다 실제 객실 수만큼, 그날 이미 있는 객실 수를 뺀 만큼만 만듭니다
 * (같은 달을 다시 실행하거나 호스트 등록이 이미 만든 날짜는 늘어나지 않음).
 * 첫 read()에서 객실 유형별 개수를 List 쿼리로 한 번 읽고, 이후에는 객실 유형 하나씩 대상 월의 객실을 만들어 내보냅니다.
 * Step 실행마다 새로 만들어집니다(@StepScope).
 */
class RoomInsertReader implements ItemReader<Room> {

    private final RoomGenerationQueries queries;
    private final YearMonth targetMonth;

    private Iterator<RoomGenerationQueries.RoomTypeRoomCount> roomTypes;
    private Map<Long, Map<LocalDate, Long>> existingRoomCounts;
    private final Deque<Room> buffer = new ArrayDeque<>();

    RoomInsertReader(RoomGenerationQueries queries, YearMonth targetMonth) {
        this.queries = queries;
        this.targetMonth = targetMonth;
    }

    @Override
    public Room read() {
        if (roomTypes == null) {
            init();
        }
        while (buffer.isEmpty() && roomTypes.hasNext()) {
            fill(roomTypes.next());
        }
        return buffer.poll();
    }

    private void init() {
        roomTypes = queries.actualRoomCounts().iterator();
        existingRoomCounts = new HashMap<>();
        for (RoomGenerationQueries.RoomDateCount row
                : queries.existingRoomCounts(targetMonth.atDay(1), targetMonth.atEndOfMonth())) {
            existingRoomCounts.computeIfAbsent(row.roomTypeId(), k -> new HashMap<>()).put(row.date(), row.count());
        }
    }

    private void fill(RoomGenerationQueries.RoomTypeRoomCount roomType) {
        Map<LocalDate, Long> existing = existingRoomCounts.getOrDefault(roomType.roomTypeId(), Map.of());
        for (LocalDate date = targetMonth.atDay(1); !date.isAfter(targetMonth.atEndOfMonth()); date = date.plusDays(1)) {
            long missing = roomType.count() - existing.getOrDefault(date, 0L);
            for (long i = 0; i < missing; i++) {
                buffer.add(Room.builder()
                        .id(UUID.randomUUID().toString())
                        .roomType(RoomType.builder().id(roomType.roomTypeId()).build())
                        .date(date)
                        .status(RoomStatus.AVAILABLE)
                        .build());
            }
        }
    }
}
