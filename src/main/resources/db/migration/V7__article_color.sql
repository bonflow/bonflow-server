-- Optional display colour (#RRGGBB) per article; empty = colour of its category.
ALTER TABLE article ADD COLUMN color VARCHAR(7) CHECK (color ~ '^#[0-9A-F]{6}$');
