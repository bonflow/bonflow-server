-- Payment methods ("Bar" is built in and the only one that takes cash) and the payment recorded with
-- each submission of an order.
CREATE TABLE payment_method (
    id         BIGSERIAL PRIMARY KEY,
    name       VARCHAR(100) NOT NULL UNIQUE,
    cash       BOOLEAN      NOT NULL DEFAULT FALSE,
    sort_order INTEGER      NOT NULL DEFAULT 0,
    active     BOOLEAN      NOT NULL DEFAULT TRUE
);
INSERT INTO payment_method (name, cash, sort_order) VALUES ('Bar', TRUE, 0);

CREATE TABLE order_payment (
    id                BIGSERIAL PRIMARY KEY,
    order_id          UUID           NOT NULL REFERENCES customer_order (id) ON DELETE CASCADE,
    submission_no     INTEGER        NOT NULL,
    payment_method_id BIGINT         NOT NULL REFERENCES payment_method (id),
    method_name       VARCHAR(100)   NOT NULL,
    amount            NUMERIC(10, 2) NOT NULL,
    tendered          NUMERIC(10, 2),
    change_given      NUMERIC(10, 2),
    paid_at           TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX idx_order_payment_order ON order_payment (order_id);
