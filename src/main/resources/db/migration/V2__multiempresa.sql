-- =====================================================================
-- E2 - Multiempresa: miembros e invitaciones por empresa.
-- Baseline V1 = esquema existente (adoptado por Flyway baseline-on-migrate).
-- =====================================================================

-- Pertenencia de usuarios a una empresa, con rol interno.
CREATE TABLE business_members (
    id          BIGSERIAL PRIMARY KEY,
    business_id BIGINT      NOT NULL REFERENCES businesses (id),
    user_id     BIGINT      NOT NULL REFERENCES users (id),
    role        VARCHAR(50) NOT NULL,
    status      VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at  TIMESTAMP,
    CONSTRAINT uk_business_member UNIQUE (business_id, user_id)
);

CREATE INDEX idx_business_member_business ON business_members (business_id);
CREATE INDEX idx_business_member_user     ON business_members (user_id);

-- Invitaciones para unirse a una empresa (token aleatorio, un solo uso, con expiración).
CREATE TABLE business_invitations (
    id          BIGSERIAL    PRIMARY KEY,
    business_id BIGINT       NOT NULL REFERENCES businesses (id),
    email       VARCHAR(255) NOT NULL,
    role        VARCHAR(50)  NOT NULL,
    token       VARCHAR(64)  NOT NULL UNIQUE,
    status      VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    expires_at  TIMESTAMP    NOT NULL,
    created_at  TIMESTAMP
);

CREATE INDEX idx_invitation_business ON business_invitations (business_id);
CREATE INDEX idx_invitation_token    ON business_invitations (token);

-- Backfill: cada owner actual pasa a ser ADMIN_EMPRESA de su empresa.
-- Idempotente: no duplica si ya existe la membresía.
INSERT INTO business_members (business_id, user_id, role, status, created_at)
SELECT b.id, b.owner_id, 'ADMIN_EMPRESA', 'ACTIVE', NOW()
FROM businesses b
WHERE b.owner_id IS NOT NULL
  AND NOT EXISTS (
      SELECT 1 FROM business_members m
      WHERE m.business_id = b.id
        AND m.user_id = b.owner_id
  );
