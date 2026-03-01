ALTER TABLE customer_interactions DROP CONSTRAINT IF EXISTS chk_interaction_type;
ALTER TABLE customer_interactions ADD CONSTRAINT chk_interaction_type
    CHECK (type IN ('CALL_MADE', 'CALL_RECEIVED', 'WHATSAPP_SENT', 'WHATSAPP_RECEIVED',
                    'EMAIL_SENT', 'EMAIL_RECEIVED', 'MEETING', 'NOTE', 'COTACAO'));
