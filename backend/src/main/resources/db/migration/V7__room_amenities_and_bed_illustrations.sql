CREATE TABLE room_amenity (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    room_id UUID NOT NULL REFERENCES room(id) ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 0,
    UNIQUE(room_id,name)
);
ALTER TABLE bed_configuration ADD COLUMN illustration_url TEXT;
