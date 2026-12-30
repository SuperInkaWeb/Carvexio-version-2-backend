-- =====================================================================
-- E3-04 - Kardex: historial de movimientos de inventario.
-- =====================================================================

CREATE TABLE IF NOT EXISTS inventory_movements (
    id               BIGSERIAL    PRIMARY KEY,
    business_id      BIGINT       NOT NULL REFERENCES businesses (id),
    product_id       BIGINT       NOT NULL REFERENCES products (id),
    type             VARCHAR(20)  NOT NULL,
    delta            INTEGER      NOT NULL,
    stock_before     INTEGER      NOT NULL,
    stock_after      INTEGER      NOT NULL,
    note             VARCHAR(255),
    reference        VARCHAR(100),
    created_by_id    BIGINT,
    created_by_email VARCHAR(255),
    created_at       TIMESTAMP    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_inv_mov_product  ON inventory_movements (product_id, created_at);
CREATE INDEX IF NOT EXISTS idx_inv_mov_business ON inventory_movements (business_id, created_at);
