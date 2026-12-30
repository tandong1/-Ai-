-- All announcement dates are wall-clock times in Asia/Shanghai.
CREATE TABLE IF NOT EXISTS announcements (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  title VARCHAR(100) NOT NULL,
  summary VARCHAR(200) NULL,
  content TEXT NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT FALSE,
  is_pinned BOOLEAN NOT NULL DEFAULT FALSE,
  sort_order INT NOT NULL DEFAULT 0,
  publish_at DATETIME NOT NULL,
  expire_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT chk_announcement_title CHECK (CHAR_LENGTH(TRIM(title)) > 0),
  CONSTRAINT chk_announcement_content CHECK (CHAR_LENGTH(TRIM(content)) > 0 AND CHAR_LENGTH(content) <= 10000),
  CONSTRAINT chk_announcement_dates CHECK (expire_at IS NULL OR expire_at > publish_at),
  INDEX idx_announcement_active (enabled, publish_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
