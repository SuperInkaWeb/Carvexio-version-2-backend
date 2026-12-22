-- =====================================================================
-- E3-07 - Valoracion de existencias (costo promedio ponderado).
-- =====================================================================

-- Costo unitario actual del producto (promedio ponderado de sus entradas). NULL = sin costo.
ALTER TABLE products ADD COLUMN IF NOT EXISTS unit_cost NUMERIC(14, 4);

-- Costo unitario con el que entro una ENTRADA (solo cuando se indico).
ALTER TABLE inventory_movements ADD COLUMN IF NOT EXISTS unit_cost NUMERIC(14, 4);
