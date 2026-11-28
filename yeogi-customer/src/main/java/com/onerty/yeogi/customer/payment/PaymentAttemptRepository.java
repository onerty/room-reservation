package com.onerty.yeogi.customer.payment;

import com.onerty.yeogi.common.room.PaymentAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

/** 결제 시도 저장(U5 BR1.6). 결제와 같은 트랜잭션에서만 씁니다. */
public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, Long> {
}
