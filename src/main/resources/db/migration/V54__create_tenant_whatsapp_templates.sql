-- Mapa, POR TENANT, de NotificationType -> template HSM aprovado na WABA daquele tenant.
--
-- Existe por uma restrição da Meta, não por gosto de normalizar: fora da janela de 24h desde a última
-- mensagem do associado, `type: "text"` é REJEITADO (erro 131047). A única forma suportada de iniciar
-- conversa é um template HSM previamente aprovado — e a aprovação é por WABA, ou seja, por tenant.
--
-- Tabela, e não uma coluna JSONB em `tenants`: o mapeamento é consultado por chave (tenant + tipo) no
-- caminho de envio, e a UNIQUE impede que duas linhas disputem o mesmo gatilho. Também não há nenhuma
-- coluna JSONB no schema hoje.
CREATE TABLE tenant_whatsapp_templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    notification_type VARCHAR(40) NOT NULL,
    template_name VARCHAR(120) NOT NULL,   -- nome aprovado na WABA DO TENANT
    language_code VARCHAR(10) NOT NULL DEFAULT 'pt_BR',
    -- Desativar sem apagar: template reprovado pela Meta volta a ser rejeitado no envio, e o operador
    -- precisa poder desligar o canal sem perder o registro de qual nome estava mapeado.
    active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- @Version de BaseEntity. Sem ela ddl-auto=validate derruba o boot.
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_tenant_whatsapp_template UNIQUE (tenant_id, notification_type)
);
