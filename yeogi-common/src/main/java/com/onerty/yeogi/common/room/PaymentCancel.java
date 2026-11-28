package com.onerty.yeogi.common.room;

import com.onerty.yeogi.common.room.enums.CancelType;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentCancel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private LocalDateTime canceledAt;
    private String reason;
    private int refundAmount;

    /** 취소 유형(FR2.1, FR3.1). U5가 만드는 환불 기록은 늘 CUSTOMER_CANCEL입니다. V7 이전 행은 없습니다. */
    @Enumerated(EnumType.STRING)
    private CancelType cancelType;

    /** 생성 시각(UTC). */
    private LocalDateTime createdAt;

    @ManyToOne
    @JoinColumn(name = "payment_id")
    private Payment payment;
}
