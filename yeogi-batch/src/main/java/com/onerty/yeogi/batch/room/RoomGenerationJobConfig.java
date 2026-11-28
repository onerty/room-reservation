package com.onerty.yeogi.batch.room;

import com.onerty.yeogi.batch.room.repository.*;
import com.onerty.yeogi.common.room.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemWriter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@Configuration
@RequiredArgsConstructor
@Slf4j
public class RoomGenerationJobConfig {

    public static final String JOB_NAME = "RoomGenerationJob2";

    private final JobRepository jobRepository;
    private final PlatformTransactionManager transactionManager;
    private final RoomRepository roomRepository;
    private final RoomTypeStockRepository stockRepository;
    private final RoomTypeRepository roomTypeRepository;
    private final RoomGenerationQueries roomGenerationQueries;
    private final Clock clock;

    /** 업무 날짜 기준 시간대(ADR-015). */
    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");

    /** 생성 대상 월: KST 기준 다음 달. */
    YearMonth targetMonth() {
        return YearMonth.now(clock.withZone(BUSINESS_ZONE)).plusMonths(1);
    }

    @Bean
    @StepScope
    public ItemReader<Room> roomInsertReader() {
        return new RoomInsertReader(roomGenerationQueries, targetMonth());
    }

    @Bean
    public ItemWriter<Room> roomInsertWriter() {
        return roomRepository::saveAll;
    }

    @Bean
    public Step roomInsertStep() {
        return new StepBuilder("roomInsertStep", jobRepository)
                .<Room, Room>chunk(100, transactionManager)
                .reader(roomInsertReader())
                .writer(roomInsertWriter())
                .build();
    }

    @Bean
    @StepScope
    public ItemReader<RoomTypeStock> stockUpdateReader() {
        YearMonth nextMonth = targetMonth();
        return new ItemReader<>() {
            private final List<RoomTypeStock> stocks = new ArrayList<>();
            private boolean initialized = false;

            @Override
            public RoomTypeStock read() {
                if (!initialized) {
                    List<RoomType> roomTypes = roomTypeRepository.findAll();
                    LocalDate start = nextMonth.atDay(1);
                    LocalDate end = nextMonth.atEndOfMonth();

                    for (RoomType roomType : roomTypes) {
                        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
                            RoomTypeDateId id = new RoomTypeDateId(roomType.getId(), date);
                            if (stockRepository.existsById(id)) continue; // 멱등성 처리

                            int count = roomRepository.countByRoomTypeAndDate(roomType, date);
                            stocks.add(RoomTypeStock.builder()
                                    .id(id)
                                    .stock(count)
                                    .build());
                        }
                    }

                    initialized = true;
                }

                return stocks.isEmpty() ? null : stocks.remove(0);
            }
        };
    }

    @Bean
    public ItemWriter<RoomTypeStock> stockUpdateWriter() {
        return stockRepository::saveAll;
    }

    @Bean
    public Step stockUpdateStep() {
        return new StepBuilder("stockUpdateStep", jobRepository)
                .<RoomTypeStock, RoomTypeStock>chunk(100, transactionManager)
                .reader(stockUpdateReader())
                .writer(stockUpdateWriter())
                .build();
    }

    @Bean
    public Job roomGenerationJob() {
        return new JobBuilder(JOB_NAME, jobRepository)
                .start(roomInsertStep())
                .next(stockUpdateStep())
                .build();
    }
}
