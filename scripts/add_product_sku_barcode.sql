-- ============================================================================
-- Carvexio · E3-01 · SKU y codigo de barras en productos
-- El proyecto no usa migraciones automaticas en produccion (ddl-auto=validate),
-- por lo que este script debe ejecutarse manualmente una vez en cada entorno,
-- ANTES de desplegar el codigo que usa las columnas.
-- Es idempotente: se puede correr mas de una vez.
-- ============================================================================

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
