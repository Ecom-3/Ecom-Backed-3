-- Schema-only bootstrap for catalog-service. No demo products, stores, coupons, or banners.
CREATE DATABASE IF NOT EXISTS `catalog_service` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE `catalog_service`;

CREATE TABLE IF NOT EXISTS categories (
  id BINARY(16) NOT NULL PRIMARY KEY,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  active BIT(1) NOT NULL,
  description VARCHAR(1000) NULL,
  name VARCHAR(120) NOT NULL,
  slug VARCHAR(140) NOT NULL,
  thumbnail_url VARCHAR(2048) NULL,
  CONSTRAINT uk_categories_slug UNIQUE (slug)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS products (
  id BINARY(16) NOT NULL PRIMARY KEY,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  about_source TEXT NULL,
  best_seller BOOLEAN NOT NULL DEFAULT FALSE,
  global_product BOOLEAN NOT NULL DEFAULT FALSE,
  fulfillment_type VARCHAR(40) NULL,
  delivery_method VARCHAR(80) NULL,
  brand VARCHAR(120) NULL,
  description TEXT NULL,
  featured BOOLEAN NOT NULL DEFAULT FALSE,
  highlights TEXT NULL,
  ingredients TEXT NULL,
  name VARCHAR(180) NOT NULL,
  new_arrival BOOLEAN NOT NULL DEFAULT FALSE,
  pack VARCHAR(80) NULL,
  shelf_life VARCHAR(80) NULL,
  sku VARCHAR(100) NOT NULL,
  slug VARCHAR(200) NOT NULL,
  special BOOLEAN NOT NULL DEFAULT FALSE,
  specifications TEXT NULL,
  status ENUM('DRAFT','ACTIVE','INACTIVE') NOT NULL,
  tags TEXT NULL,
  type VARCHAR(80) NULL,
  category_id BINARY(16) NOT NULL,
  subcategory VARCHAR(80) NULL,
  owner_location VARCHAR(160) NULL,
  owner_store_id VARCHAR(100) NULL,
  CONSTRAINT uk_products_slug UNIQUE (slug),
  CONSTRAINT uk_products_sku UNIQUE (sku),
  CONSTRAINT fk_products_category FOREIGN KEY (category_id) REFERENCES categories(id),
  KEY idx_products_category (category_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS product_variants (
  id BINARY(16) NOT NULL PRIMARY KEY,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  active BIT(1) NOT NULL,
  attributes JSON NULL,
  compare_at_price DECIMAL(19,2) NULL,
  name VARCHAR(180) NOT NULL,
  price DECIMAL(19,2) NOT NULL,
  sku VARCHAR(100) NOT NULL,
  product_id BINARY(16) NOT NULL,
  CONSTRAINT uk_product_variants_sku UNIQUE (sku),
  CONSTRAINT fk_product_variants_product FOREIGN KEY (product_id) REFERENCES products(id),
  KEY idx_product_variants_product (product_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS product_images (
  id BINARY(16) NOT NULL PRIMARY KEY,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  alt_text VARCHAR(255) NULL,
  display_order INT NOT NULL,
  primary_image BIT(1) NOT NULL,
  url VARCHAR(2048) NOT NULL,
  product_id BINARY(16) NOT NULL,
  CONSTRAINT fk_product_images_product FOREIGN KEY (product_id) REFERENCES products(id),
  KEY idx_product_images_product (product_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS stores (
  id VARCHAR(100) NOT NULL PRIMARY KEY,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  address VARCHAR(700) NOT NULL,
  admin_name VARCHAR(180) NULL,
  alternate_phone VARCHAR(30) NULL,
  area VARCHAR(160) NULL,
  city VARCHAR(120) NULL,
  delivery_charge DECIMAL(10,2) NULL,
  delivery_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  delivery_eta_minutes INT NULL,
  delivery_modes VARCHAR(300) NULL,
  delivery_notes VARCHAR(500) NULL,
  is_new BOOLEAN NOT NULL DEFAULT FALSE,
  delivery_radius_km DECIMAL(8,2) NULL,
  description VARCHAR(1000) NULL,
  district VARCHAR(120) NULL,
  door_number VARCHAR(80) NULL,
  email VARCHAR(180) NULL,
  free_delivery_above DECIMAL(10,2) NULL,
  gst_number VARCHAR(30) NULL,
  landmark VARCHAR(180) NULL,
  latitude DECIMAL(10,7) NULL,
  location VARCHAR(160) NULL,
  location_accuracy_meters DECIMAL(10,2) NULL,
  logo_url VARCHAR(2048) NULL,
  longitude DECIMAL(10,7) NULL,
  name VARCHAR(180) NOT NULL,
  phone VARCHAR(30) NULL,
  pickup_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  pincode VARCHAR(20) NULL,
  provider VARCHAR(40) NOT NULL,
  provider_osm_id VARCHAR(40) NULL,
  provider_osm_type VARCHAR(20) NULL,
  provider_place_id VARCHAR(120) NULL,
  state VARCHAR(120) NULL,
  status VARCHAR(40) NULL,
  store_code VARCHAR(60) NULL,
  store_rating DECIMAL(3,2) NULL,
  street_name VARCHAR(180) NULL,
  CONSTRAINT uk_stores_name UNIQUE (name),
  KEY idx_stores_status (status),
  KEY idx_stores_code (store_code)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS store_managers (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  store_id VARCHAR(100) NOT NULL,
  name VARCHAR(180) NOT NULL,
  email VARCHAR(180) NOT NULL,
  mobile VARCHAR(30) NULL,
  password_hash VARCHAR(255) NULL,
  status VARCHAR(40) NOT NULL DEFAULT 'Active',
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  CONSTRAINT fk_store_managers_store FOREIGN KEY (store_id) REFERENCES stores(id),
  KEY idx_store_managers_store (store_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS store_delivery_zones (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  delivery_charge DECIMAL(10,2) NOT NULL,
  estimated_delivery_max INT NULL,
  estimated_delivery_min INT NULL,
  free_delivery_above DECIMAL(10,2) NULL,
  max_radius_km DECIMAL(8,2) NOT NULL,
  min_radius_km DECIMAL(8,2) NOT NULL,
  minimum_order DECIMAL(10,2) NULL,
  status VARCHAR(40) NOT NULL,
  store_id VARCHAR(100) NOT NULL,
  location_id VARCHAR(100) NULL,
  CONSTRAINT fk_store_delivery_zones_store FOREIGN KEY (store_id) REFERENCES stores(id),
  KEY idx_store_delivery_zones_location (location_id),
  KEY idx_store_delivery_zones_store (store_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS store_delivery_methods (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  cutoff_time VARCHAR(20) NULL,
  delivery_charge DECIMAL(10,2) NULL,
  delivery_type VARCHAR(60) NOT NULL,
  enabled BIT(1) NOT NULL,
  estimated_time VARCHAR(80) NULL,
  settings_configuration TEXT NULL,
  store_id VARCHAR(100) NOT NULL,
  delivery_zone_id BIGINT NULL,
  CONSTRAINT fk_store_delivery_methods_store FOREIGN KEY (store_id) REFERENCES stores(id),
  CONSTRAINT fk_store_delivery_methods_zone FOREIGN KEY (delivery_zone_id) REFERENCES store_delivery_zones(id) ON DELETE CASCADE,
  KEY idx_store_delivery_methods_store (store_id),
  KEY idx_store_delivery_methods_zone (delivery_zone_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS store_products (
  id BINARY(16) NOT NULL PRIMARY KEY,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  available BIT(1) NOT NULL,
  price_override DECIMAL(19,2) NULL,
  store_id VARCHAR(100) NOT NULL,
  store_name VARCHAR(180) NULL,
  product_id BINARY(16) NOT NULL,
  CONSTRAINT uk_store_products_store_product UNIQUE (store_id, product_id),
  CONSTRAINT fk_store_products_product FOREIGN KEY (product_id) REFERENCES products(id),
  KEY idx_store_products_product (product_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS banners (
  id BINARY(16) NOT NULL PRIMARY KEY,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  description VARCHAR(1000) NULL,
  ends_on DATE NULL,
  image_url MEDIUMTEXT NOT NULL,
  location_id VARCHAR(100) NULL,
  mobile_image_url MEDIUMTEXT NULL,
  scope VARCHAR(20) NOT NULL,
  sort_order INT NOT NULL,
  starts_on DATE NULL,
  status VARCHAR(20) NOT NULL,
  store_id VARCHAR(100) NULL,
  target_url VARCHAR(2048) NULL,
  title VARCHAR(180) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS coupons (
  id BINARY(16) NOT NULL PRIMARY KEY,
  code VARCHAR(64) NOT NULL,
  coupon_name VARCHAR(180) NOT NULL,
  description TEXT NULL,
  discount_type VARCHAR(20) NOT NULL,
  discount DECIMAL(12,2) NOT NULL,
  minimum_order DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  maximum_discount DECIMAL(12,2) NULL,
  start_date DATE NOT NULL,
  expiry DATE NOT NULL,
  usage_limit INT NOT NULL,
  per_user_limit INT NULL,
  scope VARCHAR(20) NOT NULL DEFAULT 'GLOBAL',
  location VARCHAR(150) NULL,
  store VARCHAR(150) NULL,
  product VARCHAR(180) NULL,
  category VARCHAR(180) NULL,
  eligibility VARCHAR(60) NOT NULL DEFAULT 'All customers',
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT uk_coupons_code UNIQUE (code),
  CONSTRAINT chk_coupons_discount_positive CHECK (discount > 0),
  CONSTRAINT chk_coupons_minimum_nonnegative CHECK (minimum_order >= 0),
  CONSTRAINT chk_coupons_usage_positive CHECK (usage_limit > 0),
  KEY idx_coupons_status_dates (status, start_date, expiry),
  KEY idx_coupons_scope (scope, location, store)
) ENGINE=InnoDB;
