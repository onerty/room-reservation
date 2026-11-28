package com.onerty.yeogi.common.room;

import com.onerty.yeogi.common.room.enums.PaymentAttemptResult;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * 결제 요청 한 건의 기록(U5 FR6.1, ADR-008). 성공·실패를 모두 남기고, 확정 결제({@link Payment})와 따로 둡니다.
 * 결제 수단 정보는 저장하지 않습니다(NFR7.48). 열 이름·순서·외래 키 이름은 V7과 같습니다(U5 infrastructure-specification 1.1절).
 */
@Entity
@Table(name = "payment_attempt",
        indexes = @Index(name = "ix_payment_attempt_reservation", columnList = "reservation_id, attempted_at"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_id", foreignKey = @ForeignKey(name = "fk_payment_attempt_reservation"))
    private Reservation reservation;

    @Column(nullable = false)
    private int requestedAmount;

    private Integer expectedAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentAttemptResult result;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id", foreignKey = @ForeignKey(name = "fk_payment_attempt_payment"))
    private Payment payment;

    /** 토큰의 회원 ID. 기존 행 복사분은 없습니다. */
    private Long requestedBy;

    /** UTC. 기존 행 복사분은 원래 paid_at입니다. */
    private LocalDateTime attemptedAt;

    @Column(length = 20)
    private String legacyStatus;
}
