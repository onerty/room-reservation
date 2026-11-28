UPDATE users
SET created_at = DATE_SUB(created_at, INTERVAL 9 HOUR),
    updated_at = DATE_SUB(updated_at, INTERVAL 9 HOUR);

UPDATE terms
SET created_at = DATE_SUB(created_at, INTERVAL 9 HOUR),
    updated_at = DATE_SUB(updated_at, INTERVAL 9 HOUR);

UPDATE reservation
SET created_at = DATE_SUB(created_at, INTERVAL 9 HOUR),
    updated_at = DATE_SUB(updated_at, INTERVAL 9 HOUR);

UPDATE agreement
SET created_at = DATE_SUB(created_at, INTERVAL 9 HOUR),
    updated_at = DATE_SUB(updated_at, INTERVAL 9 HOUR);

UPDATE payment SET paid_at = DATE_SUB(paid_at, INTERVAL 9 HOUR);

UPDATE payment_cancel SET canceled_at = DATE_SUB(canceled_at, INTERVAL 9 HOUR);
