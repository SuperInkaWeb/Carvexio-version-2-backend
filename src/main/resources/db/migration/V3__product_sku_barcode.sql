-- =====================================================================
-- E3-01 - SKU y codigo de barras en productos.
-- =====================================================================

ALTER TABLE products ADD COLUMN IF NOT EXISTS sku VARCHAR(64);
ALTER TABLE products ADD COLUMN IF NOT EXISTS barcode VARCHAR(64);

-- Un SKU no puede repetirse dentro del mismo negocio entre productos activos
-- (sin distinguir mayusculas). Los productos sin SKU quedan fuera de la regla.
CREATE UNIQUE INDEX IF NOT EXISTS uk_products_business_sku
    ON products (business_id, lower(sku))
    WHERE sku IS NOT NULL AND active = true;

-- Busqueda por codigo de barras dentro de un negocio.
CREATE INDEX IF NOT EXISTS idx_products_business_barcode
    ON products (business_id, barcode)
    WHERE barcode IS NOT NULL;
