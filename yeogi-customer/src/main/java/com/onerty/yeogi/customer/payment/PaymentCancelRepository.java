package com.onerty.yeogi.customer.payment;

import com.onerty.yeogi.common.room.PaymentCancel;
import org.springframework.data.jpa.repository.JpaRepository;

/** 환불 기록 저장(U5 BR2.2). 취소와 같은 트랜잭션에서만 씁니다. */
public interface PaymentCancelRepository extends JpaRepository<PaymentCancel, Long> {
}
