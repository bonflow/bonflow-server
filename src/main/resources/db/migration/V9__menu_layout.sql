-- Free arrangement of the articles in the app, per device type. A layout is either the plain
-- alphabetical menu (no rows besides the layout itself) or a tree of folders; each folder is a grid
-- whose slots hold an article or a subfolder. Slot position = row * columns + column.
CREATE TABLE menu_layout (
    id          BIGSERIAL PRIMARY KEY,
    device_type VARCHAR(20) NOT NULL UNIQUE CHECK (device_type IN ('PHONE', 'TABLET')),
    mode        VARCHAR(20) NOT NULL DEFAULT 'ALPHABETICAL' CHECK (mode IN ('ALPHABETICAL', 'CUSTOM')),
    columns     INTEGER     NOT NULL CHECK (columns BETWEEN 2 AND 8)
);
INSERT INTO menu_layout (device_type, columns) VALUES ('PHONE', 3), ('TABLET', 6);

CREATE TABLE menu_folder (
    id        BIGSERIAL PRIMARY KEY,
    layout_id BIGINT       NOT NULL REFERENCES menu_layout (id) ON DELETE CASCADE,
    parent_id BIGINT       REFERENCES menu_folder (id) ON DELETE CASCADE,
    name      VARCHAR(100) NOT NULL,
    color     VARCHAR(7) CHECK (color ~ '^#[0-9A-F]{6}$')
);
CREATE INDEX idx_menu_folder_layout ON menu_folder (layout_id);

CREATE TABLE menu_slot (
    id              BIGSERIAL PRIMARY KEY,
    folder_id       BIGINT  NOT NULL REFERENCES menu_folder (id) ON DELETE CASCADE,
    position        INTEGER NOT NULL CHECK (position >= 0),
    article_id      BIGINT  REFERENCES article (id) ON DELETE CASCADE,
    child_folder_id BIGINT  REFERENCES menu_folder (id) ON DELETE CASCADE,
    CHECK ((article_id IS NULL) <> (child_folder_id IS NULL)),
    UNIQUE (folder_id, position)
);
CREATE INDEX idx_menu_slot_article ON menu_slot (article_id);
