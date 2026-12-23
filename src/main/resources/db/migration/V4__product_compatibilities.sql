-- =====================================================================
-- E3-02 - Compatibilidad vehicular de productos (marca / modelo / rango de anos).
-- =====================================================================

CREATE TABLE IF NOT EXISTS product_compatibilities (
    product_id BIGINT      NOT NULL REFERENCES products (id) ON DELETE CASCADE,
    make       VARCHAR(60) NOT NULL,
    model      VARCHAR(60),
    year_from  INTEGER,
    year_to    INTEGER
);

CREATE INDEX IF NOT EXISTS idx_product_compat_product ON product_compatibilities (product_id);
CREATE INDEX IF NOT EXISTS idx_product_compat_make ON product_compatibilities (lower(make));
