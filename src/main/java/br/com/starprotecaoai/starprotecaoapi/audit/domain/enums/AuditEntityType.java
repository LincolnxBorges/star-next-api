package br.com.starprotecaoai.starprotecaoapi.audit.domain.enums;

public enum AuditEntityType {
    SINISTRO,
    CONTRACT,
    QUOTATION,
    FINANCIAL_ENTRY,
    SELLER,
    // Sem migration: V28:4 grava entity_type como VARCHAR(50) sem CHECK constraint.
    LEAD
}
