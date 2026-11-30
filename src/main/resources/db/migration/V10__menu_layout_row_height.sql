-- Height of a tile in the app, per device type (dp).
ALTER TABLE menu_layout ADD COLUMN row_height INTEGER NOT NULL DEFAULT 60 CHECK (row_height BETWEEN 40 AND 140);
UPDATE menu_layout SET row_height = 72 WHERE device_type = 'TABLET';
