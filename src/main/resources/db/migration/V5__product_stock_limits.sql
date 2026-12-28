-- =====================================================================
-- E3-03 - Stock minimo y maximo por producto (ambos opcionales).
-- =====================================================================

ALTER TABLE products ADD COLUMN IF NOT EXISTS min_stock INTEGER;
ALTER TABLE products ADD COLUMN IF NOT EXISTS max_stock INTEGER;
