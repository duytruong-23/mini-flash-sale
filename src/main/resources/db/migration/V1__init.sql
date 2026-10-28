CREATE TABLE orders (
  id          BIGSERIAL PRIMARY KEY,
  order_id    UUID        NOT NULL UNIQUE,
  user_id     VARCHAR(64) NOT NULL,
  product_id  VARCHAR(64) NOT NULL,
  status      VARCHAR(20) NOT NULL DEFAULT 'CREATED',
  created_at  TIMESTAMPTZ NOT NULL,
  CONSTRAINT uq_user_product UNIQUE (user_id, product_id)
);
