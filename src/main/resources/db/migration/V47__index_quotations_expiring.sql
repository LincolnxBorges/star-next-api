-- Índice parcial para a tool `oportunidades` (cotações APPROVED/PENDING a expirar, ordenadas por urgência)
-- e, de quebra, para o job de expiração de cotações. Só cobre os status "quentes" — o índice fica pequeno.
CREATE INDEX idx_quotations_expiring ON quotations(unit_id, expires_at)
    WHERE status IN ('PENDING', 'APPROVED');
