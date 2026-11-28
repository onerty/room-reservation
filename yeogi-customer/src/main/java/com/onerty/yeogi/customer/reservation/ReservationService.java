package com.onerty.yeogi.customer.reservation;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.reservation.LockFailures;
import com.onerty.yeogi.common.reservation.ReservationInventory;
import com.onerty.yeogi.common.reservation.ReservationLifecycle;
import com.onerty.yeogi.common.room.Accommodation;
import com.onerty.yeogi.common.room.Reservation;
import com.onerty.yeogi.common.room.RoomType;
import com.onerty.yeogi.common.room.enums.ReservationStatus;
import com.onerty.yeogi.common.user.User;
import com.onerty.yeogi.customer.reservation.dto.CreateReservationRequest;
import com.onerty.yeogi.customer.reservation.dto.CreateReservationResponse;
import com.onerty.yeogi.customer.room.RoomTypeRepository;
import com.onerty.yeogi.customer.user.UserRepository;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 예약 생성(U4 functional-spec 2.1). 한 트랜잭션(READ COMMITTED) 안에서 재고 행을 날짜 순으로 배타 잠금한 뒤
 * 객실을 고르고, 예약을 저장하고, 조건부로 차감·배정하고, 생성 사건을 기록합니다(BR1.1, BR1.2, BR4.2, BR5.1~BR5.5).
 * 잠금 대기 한도 3초는 이 트랜잭션에만 걸고 끝나면 되돌립니다(NFR8.4). 잠금 대기 초과·교착은 409 l0001입니다(BR5.4).
 */
@Service
public class ReservationService {

    static final String LOGGER_NAME = "reservation.create";
    static final int LOCK_WAIT_SECONDS = 3;
    private static final Logger log = LoggerFactory.getLogger(LOGGER_NAME);
    private static final Map<ErrorType, String> REASONS = Map.of(
            ErrorType.ROOM_TYPE_NOT_FOUND, "room_type_not_found",
            ErrorType.ACCOMMODATION_HOST_NOT_FOUND, "no_host",
            ErrorType.ROOM_STOCK_NOT_FOUND, "no_stock",
            ErrorType.USER_NOT_FOUND, "user_not_found",
            ErrorType.ROOM_CAPACITY_EXCEEDED, "capacity_exceeded",
            ErrorType.LOCK_ACQUISITION_FAILED, "lock_timeout");

    private final ReservationRepository reservationRepository;
    private final RoomTypeRepository roomTypeRepository;
    private final UserRepository userRepository;
    private final ReservationInventory inventory;
    private final ReservationLifecycle lifecycle;
    private final DataSource dataSource;

    @PersistenceContext
    private EntityManager entityManager;

    public ReservationService(ReservationRepository reservationRepository, RoomTypeRepository roomTypeRepository,
                              UserRepository userRepository, ReservationInventory inventory, ReservationLifecycle lifecycle,
                              DataSource dataSource) {
        this.reservationRepository = reservationRepository;
        this.roomTypeRepository = roomTypeRepository;
        this.userRepository = userRepository;
        this.inventory = inventory;
        this.lifecycle = lifecycle;
        this.dataSource = dataSource;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreateReservationResponse reserveRoom(CreateReservationRequest req) {
        RuntimeException failure = null;
        try {
            setSessionLockWait(Integer.toString(LOCK_WAIT_SECONDS));
            CreateReservationResponse response = create(req);
            log.info("reservation.create result=success reservationId={}", response.reservationId());
            return response;
        } catch (RuntimeException error) {
            failure = LockFailures.isLockFailure(error) ? lockFailed(error) : error;
            logRejection(failure);
            throw failure;
        } finally {
            restoreSessionLockWait(failure);
        }
    }

    private CreateReservationResponse create(CreateReservationRequest req) {
        RoomType roomType = roomTypeRepository.findById(req.roomTypeId())
                .orElseThrow(() -> new YeogiException(ErrorType.ROOM_TYPE_NOT_FOUND));
        Accommodation accommodation = roomType.getAccommodation();
        if (accommodation == null || accommodation.getHost() == null) {
            throw new YeogiException(ErrorType.ACCOMMODATION_HOST_NOT_FOUND);
        }
        // 정원 확인(#68): 잠그지 않고 읽은 객실 유형으로 판단해, 정원을 넘는 요청은 재고 행을 잠그기 전에 거부합니다.
        if (req.guestCount() > roomType.getCapacity()) {
            throw new YeogiException(ErrorType.ROOM_CAPACITY_EXCEEDED);
        }

        List<LocalDate> nights = ReservationInventory.nights(req.checkIn(), req.checkOut());
        inventory.lockStocksForReservation(roomType.getId(), nights);
        List<String> roomIds = new ArrayList<>();
        for (LocalDate night : nights) {
            roomIds.add(inventory.pickAvailableRoom(roomType.getId(), night)
                    .orElseThrow(() -> new YeogiException(ErrorType.ROOM_STOCK_NOT_FOUND)));
        }

        User user = userRepository.findById(req.userId())
                .orElseThrow(() -> new YeogiException(ErrorType.USER_NOT_FOUND));

        Reservation reservation = reservationRepository.saveAndFlush(Reservation.builder()
                .user(user)
                .checkIn(req.checkIn())
                .checkOut(req.checkOut())
                .guestCount(req.guestCount())
                .status(ReservationStatus.PENDING)
                .roomType(roomType)
                .totalPrice(nights.size() * roomType.getPricePerNight())
                .accommodation(accommodation)
                .host(accommodation.getHost())
                .build());

        for (int i = 0; i < nights.size(); i++) {
            inventory.assignRoom(roomIds.get(i), reservation.getId());
            inventory.decrementStock(roomType.getId(), nights.get(i));
        }
        lifecycle.recordCreated(reservation);
        entityManager.flush();

        return new CreateReservationResponse(
                reservation.getId(),
                reservation.getCheckIn(),
                reservation.getCheckOut(),
                reservation.getGuestCount(),
                reservation.getTotalPrice(),
                reservation.getStatus().name(),
                roomType.getId(),
                user.getUserId()
        );
    }

    private static YeogiException lockFailed(RuntimeException cause) {
        YeogiException failure = new YeogiException(ErrorType.LOCK_ACQUISITION_FAILED);
        failure.initCause(cause);
        return failure;
    }

    private static void logRejection(RuntimeException failure) {
        if (!(failure instanceof YeogiException yeogi) || !REASONS.containsKey(yeogi.getErrorType())) {
            return;
        }
        String reason = REASONS.get(yeogi.getErrorType());
        if (yeogi.getErrorType() == ErrorType.LOCK_ACQUISITION_FAILED) {
            log.warn("reservation.create result=rejected reason={}", reason);
            log.debug("reservation.create lock failure cause={}", failure.getCause() == null ? null : failure.getCause().getClass().getName());
        } else {
            log.info("reservation.create result=rejected reason={}", reason);
        }
    }

    /** JDBC 문장으로 직접 실행합니다. JPA 네이티브 질의는 실행 전에 flush해서, 실패 뒤 복원할 때 원래 예외를 가릴 수 있습니다. */
    private void setSessionLockWait(String value) {
        entityManager.unwrap(Session.class).doWork(connection -> execute(connection, value));
    }

    private void restoreSessionLockWait(RuntimeException primary) {
        try {
            entityManager.unwrap(Session.class).doWork(connection -> {
                try {
                    execute(connection, "DEFAULT");
                } catch (SQLException restoreFailure) {
                    evict(connection);
                    throw restoreFailure;
                }
            });
        } catch (RuntimeException restoreFailure) {
            log.error("reservation.create lock wait restore failed; connection evicted");
            if (primary != null) {
                primary.addSuppressed(restoreFailure);
            } else {
                throw restoreFailure;
            }
        }
    }

    private static void execute(Connection connection, String value) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET SESSION innodb_lock_wait_timeout = " + value);
        }
    }

    private void evict(Connection connection) {
        try {
            if (dataSource.isWrapperFor(HikariDataSource.class)) {
                dataSource.unwrap(HikariDataSource.class).evictConnection(connection);
            }
        } catch (SQLException | RuntimeException ignored) {
            // 풀에서 빼지 못해도 원래 오류를 우선합니다. 끊긴 연결은 풀이 검사할 때 버립니다.
        }
    }
}
