SET @column_exists = (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'form_links'
      AND column_name = 'processing_at'
);

SET @sql = IF(
    @column_exists = 0,
    'ALTER TABLE form_links ADD COLUMN processing_at DATETIME DEFAULT NULL',
    'SELECT 1'
);

PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
