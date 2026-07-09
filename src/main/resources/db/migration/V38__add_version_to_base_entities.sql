-- Optimistic locking (@Version em BaseEntity): coluna `version` em todas as tabelas cujas
-- entidades estendem BaseEntity. Linhas existentes recebem 0; Hibernate incrementa a cada update.
-- Excluídas de propósito: audit_logs, seller_unit_assignments, sinistro_documents (não estendem BaseEntity).

ALTER TABLE blacklist_entries       ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE contracts               ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE customers               ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE customer_addresses      ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE customer_interactions   ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE file_resources          ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE financial_entries       ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE pricing_rules           ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE quotations              ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE refresh_tokens          ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE round_robin_configs     ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE sellers                 ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE seller_goals            ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE sinistros               ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE tenants                 ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE units                   ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE users                   ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE user_tenant_roles       ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE user_unit_assignments   ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE vehicles                ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE whatsapp_flow_sessions  ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
