ALTER TABLE room_image ADD COLUMN storage_provider VARCHAR(30);
ALTER TABLE room_image ADD COLUMN storage_public_id VARCHAR(255);
CREATE INDEX room_image_storage_idx ON room_image(storage_provider, storage_public_id);
