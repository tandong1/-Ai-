-- Repair an existing database where the product-import migration was skipped or
-- stopped after adding some columns. Safe to run again; does not change rows.
-- Run with the mysql CLI against the study_system database.

CREATE TABLE IF NOT EXISTS product_drafts (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 source_id VARCHAR(100) NOT NULL UNIQUE,
 content_json MEDIUMTEXT NOT NULL,
 version INT NOT NULL DEFAULT 1,
 published_version INT NULL,
 gift_id BIGINT NULL UNIQUE,
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS gift_skus (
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

DROP PROCEDURE IF EXISTS repair_product_import_add_column;
DELIMITER $$
CREATE PROCEDURE repair_product_import_add_column(
 IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition VARCHAR(255)
)
BEGIN
 IF NOT EXISTS (
  SELECT 1 FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = p_table AND column_name = p_column
 ) THEN
  SET @repair_product_import_sql = CONCAT(
   'ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition
  );
  PREPARE repair_product_import_stmt FROM @repair_product_import_sql;
  EXECUTE repair_product_import_stmt;
  DEALLOCATE PREPARE repair_product_import_stmt;
 END IF;
END$$
DELIMITER ;

CALL repair_product_import_add_column('gifts', 'has_skus', 'BOOLEAN NOT NULL DEFAULT FALSE');
CALL repair_product_import_add_column('gifts', 'category', 'VARCHAR(50) NULL');
CALL repair_product_import_add_column('gifts', 'detail_images', 'JSON NULL');
CALL repair_product_import_add_column('gifts', 'verified_at', 'TIMESTAMP NULL');

CALL repair_product_import_add_column('exchange_records', 'sku_id', 'BIGINT NULL');
CALL repair_product_import_add_column('exchange_records', 'sku_snapshot', 'VARCHAR(255) NULL');
CALL repair_product_import_add_column('exchange_records', 'product_snapshot', 'TEXT NULL');
CALL repair_product_import_add_column('exchange_records', 'request_payload_hash', 'VARCHAR(64) NULL');
CALL repair_product_import_add_column('exchange_records', 'tracking_company', 'VARCHAR(100) NULL');
CALL repair_product_import_add_column('exchange_records', 'tracking_no', 'VARCHAR(100) NULL');
CALL repair_product_import_add_column('exchange_records', 'cancel_reason', 'VARCHAR(500) NULL');

DROP PROCEDURE repair_product_import_add_column;

-- Fail visibly if a required column or table is still missing.
SELECT has_skus, category, detail_images, verified_at FROM gifts LIMIT 0;
SELECT sku_id, sku_snapshot, product_snapshot, request_payload_hash,
 tracking_company, tracking_no, cancel_reason FROM exchange_records LIMIT 0;
SELECT id FROM gift_skus LIMIT 0;
SELECT id FROM product_drafts LIMIT 0;
