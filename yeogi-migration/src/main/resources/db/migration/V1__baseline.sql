-- Schema-only snapshot of yeogi-v2. Tables are ordered by foreign-key dependencies.
CREATE TABLE `host` (
  `host_id` bigint NOT NULL,
  `business_contact` varchar(255) DEFAULT NULL,
  `business_name` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`host_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `accommodation` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `location` varchar(255) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `host_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKxlitwn68lomveiyomtuuys4a` (`host_id`),
  CONSTRAINT `FKxlitwn68lomveiyomtuuys4a` FOREIGN KEY (`host_id`) REFERENCES `host` (`host_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `nickname` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `type` enum('ADJECTIVE1','ADJECTIVE2','NOUN') DEFAULT NULL,
  `value` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `room_type` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `capacity` int NOT NULL,
  `description` varchar(255) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `price_per_night` int NOT NULL,
  `accommodation_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKpgf5xn5gnl524gbtxqpnwcl9x` (`accommodation_id`),
  CONSTRAINT `FKpgf5xn5gnl524gbtxqpnwcl9x` FOREIGN KEY (`accommodation_id`) REFERENCES `accommodation` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `actual_room` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `floor` varchar(255) DEFAULT NULL,
  `room_number` varchar(255) DEFAULT NULL,
  `room_type_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKp5ml96t7wogv1tk0ai82318fg` (`room_type_id`),
  CONSTRAINT `FKp5ml96t7wogv1tk0ai82318fg` FOREIGN KEY (`room_type_id`) REFERENCES `room_type` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `room_type_stock` (
  `date` date NOT NULL,
  `room_type_id` bigint NOT NULL,
  `stock` int NOT NULL,
  PRIMARY KEY (`date`,`room_type_id`),
  KEY `FKll438rm7h2wbmieyrp4brxnha` (`room_type_id`),
  CONSTRAINT `FKll438rm7h2wbmieyrp4brxnha` FOREIGN KEY (`room_type_id`) REFERENCES `room_type` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `terms` (
  `term_id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `content` text,
  `is_required` bit(1) NOT NULL,
  `jpa_version` int DEFAULT NULL,
  `title` varchar(255) DEFAULT NULL,
  `version` int DEFAULT NULL,
  PRIMARY KEY (`term_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `users` (
  `user_id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `birth_date` varchar(255) DEFAULT NULL,
  `gender` varchar(255) DEFAULT NULL,
  `nickname` varchar(255) DEFAULT NULL,
  `phone_number` varchar(255) DEFAULT NULL,
  `user_identifier` varchar(255) DEFAULT NULL,
  `user_password` varchar(255) DEFAULT NULL,
  `user_type` int DEFAULT NULL,
  PRIMARY KEY (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `agreement` (
  `title` varchar(255) NOT NULL,
  `version` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `is_agreed` bit(1) NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`title`,`user_id`,`version`),
  KEY `FKsihbk94e9up66g55uc4gw4ip1` (`user_id`),
  CONSTRAINT `FKsihbk94e9up66g55uc4gw4ip1` FOREIGN KEY (`user_id`) REFERENCES `users` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `reservation` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `check_in` date DEFAULT NULL,
  `check_out` date DEFAULT NULL,
  `guest_count` int NOT NULL,
  `status` enum('CANCELED','PENDING','RESERVED') DEFAULT NULL,
  `total_price` int NOT NULL,
  `version` bigint DEFAULT NULL,
  `room_type_id` bigint DEFAULT NULL,
  `user_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKepoxdh325da91f4wvhjry07el` (`room_type_id`),
  KEY `FKrea93581tgkq61mdl13hehami` (`user_id`),
  CONSTRAINT `FKepoxdh325da91f4wvhjry07el` FOREIGN KEY (`room_type_id`) REFERENCES `room_type` (`id`),
  CONSTRAINT `FKrea93581tgkq61mdl13hehami` FOREIGN KEY (`user_id`) REFERENCES `users` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `payment` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `amount` int NOT NULL,
  `paid_at` datetime(6) DEFAULT NULL,
  `status` enum('CANCELED','COMPLETED','FAILED','PENDING') DEFAULT NULL,
  `reservation_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK3llq7oxcs9j7vlujfdf16jmu` (`reservation_id`),
  CONSTRAINT `FKrewpj5f9v9xehy4ga8g221nw1` FOREIGN KEY (`reservation_id`) REFERENCES `reservation` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `payment_cancel` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `canceled_at` datetime(6) DEFAULT NULL,
  `reason` varchar(255) DEFAULT NULL,
  `refund_amount` int NOT NULL,
  `payment_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKimm8rfh30xf2b772xl63x43g2` (`payment_id`),
  CONSTRAINT `FKimm8rfh30xf2b772xl63x43g2` FOREIGN KEY (`payment_id`) REFERENCES `payment` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `room` (
  `id` varchar(255) NOT NULL,
  `date` date DEFAULT NULL,
  `floor` varchar(255) DEFAULT NULL,
  `room_number` varchar(255) DEFAULT NULL,
  `status` enum('AVAILABLE','RESERVED') DEFAULT NULL,
  `reservation_id` bigint DEFAULT NULL,
  `room_type_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKbqjc1we17tbqewgyxup8i010w` (`reservation_id`),
  KEY `FKd468eq7j1cbue8mk20qfrj5et` (`room_type_id`),
  CONSTRAINT `FKbqjc1we17tbqewgyxup8i010w` FOREIGN KEY (`reservation_id`) REFERENCES `reservation` (`id`),
  CONSTRAINT `FKd468eq7j1cbue8mk20qfrj5et` FOREIGN KEY (`room_type_id`) REFERENCES `room_type` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
