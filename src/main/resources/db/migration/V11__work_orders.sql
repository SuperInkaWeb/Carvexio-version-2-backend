-- =====================================================================
-- E6-01 - Ordenes de trabajo: recepcion de vehiculos en taller.
-- V11: V6..V10 estan reservadas por la pila de inventario (E3-04..E3-08).
-- =====================================================================

CREATE TABLE work_orders (
    id                   BIGSERIAL     PRIMARY KEY,
    business_id          BIGINT        NOT NULL REFERENCES businesses (id),
    local_id             BIGINT        REFERENCES locales (id),
    client_id            BIGINT        NOT NULL REFERENCES users (id),
    vehicle_id           BIGINT        NOT NULL REFERENCES vehicles (id),
    reception_date       TIMESTAMP     NOT NULL,
    mileage_at_reception INTEGER,
    reported_issue       VARCHAR(2000) NOT NULL,
    notes                VARCHAR(2000),
    status               VARCHAR(32)   NOT NULL,
    created_at           TIMESTAMP
);

-- Listado por empresa y por empresa+sucursal (consultas frecuentes del modulo).
CREATE INDEX idx_work_orders_business       ON work_orders (business_id);
CREATE INDEX idx_work_orders_business_local ON work_orders (business_id, local_id);
CREATE INDEX idx_work_orders_vehicle        ON work_orders (vehicle_id);
