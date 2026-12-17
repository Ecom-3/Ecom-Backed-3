-- Reviewed schema-only bootstrap for customer-profile-service.
-- Creates no sample customer profiles or addresses.
CREATE DATABASE IF NOT EXISTS `customer_profiles` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE `customer_profiles`;

CREATE TABLE IF NOT EXISTS customer_profiles (
  id BINARY(16) NOT NULL,
  username VARCHAR(191) NOT NULL,
  name VARCHAR(120) NOT NULL,
  phone VARCHAR(20) NOT NULL,
  email VARCHAR(254) NULL,
  gender ENUM('FEMALE', 'MALE', 'OTHER', 'PREFER_NOT_TO_SAY') NULL,
  date_of_birth DATE NULL,
  photo MEDIUMTEXT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT uk_customer_profiles_username UNIQUE (username)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS customer_addresses (
  id BINARY(16) NOT NULL,
  username VARCHAR(191) NOT NULL,
  type VARCHAR(30) NOT NULL,
  address VARCHAR(1000) NOT NULL,
  phone VARCHAR(20) NOT NULL,
  house_number VARCHAR(120) NOT NULL,
  floor VARCHAR(50) NOT NULL,
  landmark VARCHAR(160) NULL,
  latitude DOUBLE NULL,
  longitude DOUBLE NULL,
  street VARCHAR(255) NULL,
  city VARCHAR(120) NULL,
  state VARCHAR(120) NULL,
  pincode VARCHAR(12) NULL,
  default_address BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_customer_addresses_username (username)
) ENGINE=InnoDB;
