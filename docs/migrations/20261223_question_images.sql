-- Run once after a backup, with old question-serving instances drained.
ALTER TABLE questions
  ADD COLUMN question_images JSON NULL,
  ADD COLUMN analysis_images JSON NULL,
  ADD COLUMN media_version INT NOT NULL DEFAULT 0,
  ADD COLUMN media_locked BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE question_records
  ADD COLUMN question_images JSON NULL,
  ADD COLUMN analysis_images JSON NULL;

CREATE TABLE question_image_assets (
  id CHAR(36) PRIMARY KEY,
  question_id BIGINT NOT NULL,
  usage_type VARCHAR(16) NOT NULL,
  object_key VARCHAR(512) NOT NULL UNIQUE,
  content_type VARCHAR(32) NOT NULL,
  width INT NOT NULL,
  height INT NOT NULL,
  size_bytes BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_question_status (question_id, status),
  CONSTRAINT fk_question_image_asset_question FOREIGN KEY (question_id) REFERENCES questions(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Existing answered questions cannot have their image history rewritten.
UPDATE questions q SET media_locked = TRUE
WHERE EXISTS (SELECT 1 FROM question_records r WHERE r.question_id = q.id);
-- During a rolling deployment, conservatively lock any older undelivered rows too.
UPDATE questions SET media_locked = TRUE WHERE media_locked = FALSE;
