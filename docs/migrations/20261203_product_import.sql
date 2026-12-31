-- Execute once before deploying SKU support. Existing gifts retain their prices.
CREATE TABLE product_drafts (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 source_id VARCHAR(100) NOT NULL UNIQUE,
 content_json MEDIUMTEXT NOT NULL,
 version INT NOT NULL DEFAULT 1,
 published_version INT NULL,
 gift_id BIGINT NULL UNIQUE,
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE gift_skus (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 gift_id BIGINT NOT NULL,
 source_sku_id VARCHAR(100) NOT NULL,
 spec_name VARCHAR(255) NOT NULL,
 image_url TEXT,
 base_price_fen BIGINT NOT NULL,
 points_required INT NOT NULL,
 stock INT NOT NULL DEFAULT 0,
 is_active BOOLEAN NOT NULL DEFAULT TRUE,
 version INT NOT NULL DEFAULT 1,
 UNIQUE KEY uk_gift_source_sku(gift_id,source_sku_id),
 FOREIGN KEY (gift_id) REFERENCES gifts(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE gifts
 ADD COLUMN has_skus BOOLEAN NOT NULL DEFAULT FALSE,
 ADD COLUMN category VARCHAR(50) NULL,
 ADD COLUMN detail_images JSON NULL,
 ADD COLUMN verified_at TIMESTAMP NULL;
ALTER TABLE exchange_records
 ADD COLUMN sku_id BIGINT NULL,
 ADD COLUMN sku_snapshot VARCHAR(255) NULL,
 ADD COLUMN product_snapshot TEXT NULL,
 ADD COLUMN request_payload_hash VARCHAR(64) NULL,
 ADD COLUMN tracking_company VARCHAR(100) NULL,
 ADD COLUMN tracking_no VARCHAR(100) NULL,
 ADD COLUMN cancel_reason VARCHAR(500) NULL;
