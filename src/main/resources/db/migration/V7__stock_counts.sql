-- =====================================================================
-- E3-05 - Inventario fisico: conteos y ajuste de diferencias.
-- =====================================================================

CREATE TABLE IF NOT EXISTS stock_counts (
    id               BIGSERIAL    PRIMARY KEY,
    business_id      BIGINT       NOT NULL REFERENCES businesses (id),
    status           VARCHAR(20)  NOT NULL,
    note             VARCHAR(255),
    created_by_id    BIGINT,
    created_by_email VARCHAR(255),
    created_at       TIMESTAMP    NOT NULL,
    applied_by_id    BIGINT,
    applied_by_email VARCHAR(255),
    applied_at       TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_stock_count_business ON stock_counts (business_id, created_at);

CREATE TABLE IF NOT EXISTS stock_count_lines (
    id             BIGSERIAL PRIMARY KEY,
    stock_count_id BIGINT    NOT NULL REFERENCES stock_counts (id),
    product_id     BIGINT    NOT NULL REFERENCES products (id),
    system_stock   INTEGER   NOT NULL,
    counted_stock  INTEGER   NOT NULL,
    CONSTRAINT uk_stock_count_line UNIQUE (stock_count_id, product_id)
);

CREATE INDEX IF NOT EXISTS idx_stock_count_line_count ON stock_count_lines (stock_count_id);
