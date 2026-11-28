package com.onerty.yeogi.common.room;

import com.onerty.yeogi.common.room.enums.CancelType;
import com.onerty.yeogi.common.room.enums.ReservationStatus;
import com.onerty.yeogi.common.user.Host;
import com.onerty.yeogi.common.user.User;
import com.onerty.yeogi.common.util.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Reservation extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private LocalDate checkIn;
    private LocalDate checkOut;
    private int guestCount;
    private int totalPrice;

    @Enumerated(EnumType.STRING)
    private ReservationStatus status;

    /** 취소 원인(U4 BR2.1). CANCELED가 될 때만 정해집니다. U4 이전 행은 비어 있습니다. */
    @Enumerated(EnumType.STRING)
    @Column(name = "cancel_type")
    private CancelType cancelType;

    /** 예약 시점 숙소 스냅샷(U4 BR1.1, FR5.1). 생성 때만 저장되고 이후 UPDATE에 들어가지 않습니다. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "accommodation_id", updatable = false,
            foreignKey = @ForeignKey(name = "fk_reservation_accommodation"))
    private Accommodation accommodation;

    /** 예약 시점 숙소 소유 호스트 스냅샷(U4 BR1.1, FR5.1). 숙소의 호스트가 바뀌어도 그대로입니다. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "host_id", updatable = false, foreignKey = @ForeignKey(name = "fk_reservation_host"))
    private Host host;

    @ManyToOne
    @JoinColumn(name = "room_type_id")
    private RoomType roomType;

    @ManyToOne
    @JoinColumn(name = "user_id")
    private User user;

    @Builder.Default
    @OneToMany(mappedBy = "reservation", cascade = CascadeType.ALL)
    private List<Room> rooms = new ArrayList<>();

    @OneToOne(mappedBy = "reservation", cascade = CascadeType.ALL)
    private Payment payment;

    public void addRoom(Room room) {
        rooms.add(room);
        room.setReservation(this);
    }

    @Version
    private Long version;

}
