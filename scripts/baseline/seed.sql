-- 기준선 검증용 테스트 데이터. API로 만들 수 없는 데이터만 넣습니다.
-- 호스트: 호스트 생성 API가 없음(D4). 닉네임 사전: 등록 API가 없음.
-- 고객은 회원가입 API로 만들고, 동시 예약·만료 시나리오용 보조 고객만 여기서 넣습니다.
-- 보조 고객 비밀번호는 Seed1234!의 BCrypt 해시입니다. 예약에 토큰이 필요해(#63) 로그인 API로 토큰을 받습니다.
INSERT INTO host (host_id, business_name, business_contact) VALUES
  (1, 'baseline-host', '010-0000-0000');

INSERT INTO nickname (type, value) VALUES
  ('ADJECTIVE1', '행복한'), ('ADJECTIVE1', '용감한'),
  ('ADJECTIVE2', '파란'),   ('ADJECTIVE2', '작은'),
  ('NOUN', '여우'),         ('NOUN', '고래');

INSERT INTO users (user_id, nickname, user_identifier, user_password, phone_number, user_type, created_at, updated_at) VALUES
  (900, 'seed-user', 'seed-user@baseline.test', '$2y$10$vpnm7KwoF1X463bc27g7Sunos58e80/DjuZkhTMCi3n7Crh2sn4Jm', '01000000900', 0, NOW(), NOW());
