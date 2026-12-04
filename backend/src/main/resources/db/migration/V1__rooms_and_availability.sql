CREATE TABLE hotel (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  name VARCHAR(160) NOT NULL,
  description TEXT NOT NULL DEFAULT '',
  address TEXT,
  latitude NUMERIC(9,6),
  longitude NUMERIC(9,6),
  phone VARCHAR(40),
  email VARCHAR(254),
  timezone VARCHAR(60) NOT NULL DEFAULT 'Asia/Manila',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT hotel_coordinates_pair CHECK ((latitude IS NULL) = (longitude IS NULL))
);

CREATE TABLE room (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  slug VARCHAR(100) NOT NULL UNIQUE,
  name VARCHAR(160) NOT NULL,
  description TEXT NOT NULL,
  max_guests INTEGER NOT NULL CHECK (max_guests > 0),
  price_per_night NUMERIC(12,2) NOT NULL CHECK (price_per_night >= 0),
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE room_image (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  room_id UUID NOT NULL REFERENCES room(id) ON DELETE CASCADE,
  image_url TEXT NOT NULL,
  alt_text VARCHAR(240) NOT NULL,
  sort_order INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE bed_configuration (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  room_id UUID NOT NULL REFERENCES room(id) ON DELETE CASCADE,
  bed_type VARCHAR(30) NOT NULL CHECK (bed_type IN ('SINGLE','DOUBLE','QUEEN','KING','BUNK','SOFA_BED','OTHER')),
  size VARCHAR(30) NOT NULL CHECK (size IN ('SINGLE','DOUBLE','QUEEN','KING','OTHER')),
  bed_count INTEGER NOT NULL CHECK (bed_count > 0)
);

CREATE TABLE room_unit (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  room_id UUID NOT NULL REFERENCES room(id),
  room_number VARCHAR(30) NOT NULL UNIQUE,
  active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE blocked_date (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  room_unit_id UUID NOT NULL REFERENCES room_unit(id),
  start_date DATE NOT NULL,
  end_date DATE NOT NULL,
  reason VARCHAR(240) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (end_date > start_date)
);
CREATE INDEX blocked_date_unit_range_idx ON blocked_date(room_unit_id, start_date, end_date);

CREATE INDEX room_active_price_idx ON room(active, price_per_night);
CREATE INDEX room_image_sort_idx ON room_image(room_id, sort_order);
