-- Tomato Live schema. All tables are created up front; later drops add logic, not tables.

CREATE TABLE app_users (
  id          UUID PRIMARY KEY,
  role        VARCHAR(20) NOT NULL CHECK (role IN ('CUSTOMER','RESTAURANT','RIDER','ADMIN')),
  name        VARCHAR(100),
  home_lat    DOUBLE PRECISION,
  home_lng    DOUBLE PRECISION,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE restaurants (
  id    UUID PRIMARY KEY REFERENCES app_users(id),
  name  VARCHAR(120) NOT NULL,
  lat   DOUBLE PRECISION NOT NULL,
  lng   DOUBLE PRECISION NOT NULL
);

CREATE TABLE riders (
  id          UUID PRIMARY KEY REFERENCES app_users(id),
  capacity    INT NOT NULL CHECK (capacity BETWEEN 1 AND 10),
  used_slots  INT NOT NULL DEFAULT 0,            -- active orders + pending offers
  CONSTRAINT chk_rider_slots CHECK (used_slots >= 0 AND used_slots <= capacity)
);

CREATE TABLE orders (
  id               UUID PRIMARY KEY,
  customer_id      UUID NOT NULL REFERENCES app_users(id),
  restaurant_id    UUID NOT NULL REFERENCES restaurants(id),
  rider_id         UUID REFERENCES riders(id),
  status           VARCHAR(20) NOT NULL CHECK (status IN
                     ('PLACED','ACCEPTED','READY','PICKED_UP','DELIVERED','CANCELLED')),
  payment_status   VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (payment_status IN ('PENDING','PAID','FAILED')),
  total            NUMERIC(12,2) NOT NULL CHECK (total >= 0),
  drop_lat         DOUBLE PRECISION,
  drop_lng         DOUBLE PRECISION,
  idempotency_key  VARCHAR(255),
  request_hash     CHAR(64),
  cancelled_by     VARCHAR(20),
  cancel_reason    VARCHAR(255),
  created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  paid_at          TIMESTAMPTZ,
  accepted_at      TIMESTAMPTZ,
  ready_at         TIMESTAMPTZ,
  assigned_at      TIMESTAMPTZ,
  picked_up_at     TIMESTAMPTZ,
  delivered_at     TIMESTAMPTZ,
  cancelled_at     TIMESTAMPTZ
);
CREATE UNIQUE INDEX ux_orders_idempotency ON orders(customer_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;
CREATE INDEX ix_orders_rider_active ON orders(rider_id) WHERE status IN ('READY','PICKED_UP');

CREATE TABLE order_items (
  id        BIGSERIAL PRIMARY KEY,
  order_id  UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
  name      VARCHAR(120) NOT NULL,
  qty       INT NOT NULL CHECK (qty > 0),
  price     NUMERIC(10,2) NOT NULL CHECK (price >= 0)
);
CREATE INDEX ix_order_items_order ON order_items(order_id);

CREATE TABLE order_events (
  id          BIGSERIAL PRIMARY KEY,
  order_id    UUID NOT NULL REFERENCES orders(id),
  type        VARCHAR(40) NOT NULL,
  from_status VARCHAR(20),
  to_status   VARCHAR(20),
  actor_id    UUID,
  actor_role  VARCHAR(20),
  detail      VARCHAR(255),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_order_events_order ON order_events(order_id, created_at);

CREATE TABLE payment_events (
  event_id     VARCHAR(255) PRIMARY KEY,
  type         VARCHAR(60) NOT NULL,
  order_id     UUID,
  amount       NUMERIC(12,2),
  outcome      VARCHAR(30) NOT NULL,
  received_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE dispatch_jobs (
  order_id         UUID PRIMARY KEY REFERENCES orders(id),
  status           VARCHAR(20) NOT NULL CHECK (status IN ('QUEUED','OFFERED','ASSIGNED','CANCELLED')),
  attempts         INT NOT NULL DEFAULT 0,
  next_attempt_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  last_note        VARCHAR(255),
  created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_dispatch_due ON dispatch_jobs(next_attempt_at) WHERE status = 'QUEUED';

CREATE TABLE offers (
  id            UUID PRIMARY KEY,
  order_id      UUID NOT NULL REFERENCES orders(id),
  rider_id      UUID NOT NULL REFERENCES riders(id),
  status        VARCHAR(20) NOT NULL CHECK (status IN ('PENDING','ACCEPTED','EXPIRED','DECLINED','CANCELLED')),
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at    TIMESTAMPTZ NOT NULL,
  responded_at  TIMESTAMPTZ
);
-- Defence in depth: the database itself refuses a second live offer or a second winner.
CREATE UNIQUE INDEX ux_offers_one_pending  ON offers(order_id) WHERE status = 'PENDING';
CREATE UNIQUE INDEX ux_offers_one_accepted ON offers(order_id) WHERE status = 'ACCEPTED';
CREATE INDEX ix_offers_rider_pending ON offers(rider_id)   WHERE status = 'PENDING';
CREATE INDEX ix_offers_expiry        ON offers(expires_at) WHERE status = 'PENDING';
