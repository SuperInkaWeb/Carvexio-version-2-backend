-- =====================================================================
-- E3-06 - Multi-almacen y transferencias.
-- El stock total del producto (products.stock) se mantiene; aqui se reparte por almacen.
-- =====================================================================

CREATE TABLE IF NOT EXISTS warehouses (
    id          BIGSERIAL    PRIMARY KEY,
    business_id BIGINT       NOT NULL REFERENCES businesses (id),
    name        VARCHAR(100) NOT NULL,
    address     VARCHAR(255),
    is_main     BOOLEAN      NOT NULL DEFAULT FALSE,
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMP    NOT NULL,
    CONSTRAINT uk_warehouse_name UNIQUE (business_id, name)
);

-- Un solo almacen principal por empresa.
CREATE UNIQUE INDEX IF NOT EXISTS uk_warehouse_main ON warehouses (business_id) WHERE is_main;

CREATE TABLE IF NOT EXISTS warehouse_stocks (
    id           BIGSERIAL PRIMARY KEY,
    warehouse_id BIGINT    NOT NULL REFERENCES warehouses (id),
    product_id   BIGINT    NOT NULL REFERENCES products (id),
    quantity     INTEGER   NOT NULL,
    CONSTRAINT uk_warehouse_stock UNIQUE (warehouse_id, product_id),
    CONSTRAINT ck_warehouse_stock_non_negative CHECK (quantity >= 0)
);

CREATE INDEX IF NOT EXISTS idx_warehouse_stock_product ON warehouse_stocks (product_id);

CREATE TABLE IF NOT EXISTS stock_transfers (
    id                BIGSERIAL    PRIMARY KEY,
    business_id       BIGINT       NOT NULL REFERENCES businesses (id),
    product_id        BIGINT       NOT NULL REFERENCES products (id),
    from_warehouse_id BIGINT       NOT NULL REFERENCES warehouses (id),
    to_warehouse_id   BIGINT       NOT NULL REFERENCES warehouses (id),
    quantity          INTEGER      NOT NULL,
    note              VARCHAR(255),
    created_by_id     BIGINT,
    created_by_email  VARCHAR(255),
    created_at        TIMESTAMP    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_stock_transfer_business ON stock_transfers (business_id, created_at);
CREATE INDEX IF NOT EXISTS idx_stock_transfer_product  ON stock_transfers (product_id, created_at);

-- Datos actuales: cada empresa recibe su almacen "Principal" (idempotente).
INSERT INTO warehouses (business_id, name, is_main, active, created_at)
SELECT b.id, 'Principal', TRUE, TRUE, NOW()
FROM businesses b
WHERE NOT EXISTS (SELECT 1 FROM warehouses w WHERE w.business_id = b.id AND w.is_main);

-- ... y todo el stock que ya existe queda en ese almacen (idempotente).
INSERT INTO warehouse_stocks (warehouse_id, product_id, quantity)
SELECT w.id, p.id, p.stock
FROM products p
JOIN warehouses w ON w.business_id = p.business_id AND w.is_main
WHERE p.stock IS NOT NULL AND p.stock > 0
  AND NOT EXISTS (SELECT 1 FROM warehouse_stocks s WHERE s.warehouse_id = w.id AND s.product_id = p.id);
