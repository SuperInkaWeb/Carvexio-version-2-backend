-- =====================================================================
-- E3-08 - Lotes y vencimientos.
-- Un producto puede controlarse por lotes (track_lots). Su stock total (products.stock) se mantiene;
-- aqui se reparte por lote para sacar primero lo que vence primero (FEFO) o lo que entro primero (FIFO).
-- =====================================================================

-- Interruptor por producto. Los productos existentes siguen funcionando igual (sin lotes).
ALTER TABLE products ADD COLUMN IF NOT EXISTS track_lots BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS product_lots (
    id                 BIGSERIAL     PRIMARY KEY,
    business_id        BIGINT        NOT NULL REFERENCES businesses (id),
    product_id         BIGINT        NOT NULL REFERENCES products (id),
    lot_code           VARCHAR(64)   NOT NULL,
    received_at        TIMESTAMP     NOT NULL,
    expiry_date        DATE,
    initial_quantity   INTEGER       NOT NULL,
    remaining_quantity INTEGER       NOT NULL,
    unit_cost          NUMERIC(14, 4),
    CONSTRAINT uk_product_lot UNIQUE (product_id, lot_code),
    CONSTRAINT ck_lot_remaining_non_negative CHECK (remaining_quantity >= 0)
);

CREATE INDEX IF NOT EXISTS idx_lot_product  ON product_lots (product_id);
CREATE INDEX IF NOT EXISTS idx_lot_business_expiry ON product_lots (business_id, expiry_date);

-- Trazabilidad: de que lote entro o salio cada movimiento del Kardex.
-- quantity es firmado: positivo entro al lote, negativo salio del lote.
CREATE TABLE IF NOT EXISTS inventory_movement_lots (
    id          BIGSERIAL PRIMARY KEY,
    movement_id BIGINT    NOT NULL REFERENCES inventory_movements (id),
    lot_id      BIGINT    NOT NULL REFERENCES product_lots (id),
    quantity    INTEGER   NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_mov_lot_movement ON inventory_movement_lots (movement_id);
CREATE INDEX IF NOT EXISTS idx_mov_lot_lot      ON inventory_movement_lots (lot_id);
