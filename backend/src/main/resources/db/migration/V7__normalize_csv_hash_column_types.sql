ALTER TABLE import_batch
    ALTER COLUMN file_sha256 TYPE VARCHAR(64) USING file_sha256::VARCHAR(64);

ALTER TABLE import_record
    ALTER COLUMN row_fingerprint TYPE VARCHAR(64) USING row_fingerprint::VARCHAR(64);
