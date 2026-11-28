package com.onerty.yeogi.common.room;

import com.onerty.yeogi.common.room.enums.PaymentStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private int amount;

    @Enumerated(EnumType.STRING)
    private PaymentStatus status;

    /** 확정 결제의 완료 시각(UTC, FR6.2). */
    private LocalDateTime paidAt;

    /** 생성 시각(UTC, FR4.2). V7 이전 행은 paid_at으로 채워졌거나 없습니다. */
    private LocalDateTime createdAt;

    /** 마지막 상태 변경 시각(UTC, FR4.2). */
    private LocalDateTime updatedAt;

    @OneToOne
    @JoinColumn(name = "reservation_id")
    private Reservation reservation;
}
