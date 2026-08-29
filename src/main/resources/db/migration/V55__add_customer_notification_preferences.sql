-- Preferências de notificação do associado.
--
-- Até aqui só `sellers` tinha notify_email/notify_whatsapp (V15): o associado recebia tudo, sem
-- controle e sem link de descadastro no rodapé — ausência deliberada, porque prometer um controle
-- que não existe é justamente o que a LGPD cobra. Esta migration cria o controle.
--
-- Os dois canais NÃO nascem iguais, e a assimetria é o ponto:
--   * e-mail  → default true  (opt-out). É o canal garantido e transacional do módulo.
--   * whatsapp→ default false (opt-in). A Meta EXIGE opt-in para disparar template HSM; sem
--     consentimento registrado, mandar é violar a política da plataforma, não só a LGPD.
--
-- whatsapp_opt_in_at/_source existem para PROVAR o consentimento. Tanto a Meta quanto a LGPD pedem
-- que o operador consiga demonstrar quando e por onde a pessoa consentiu; um booleano sozinho não
-- responde isso.
ALTER TABLE customers
    ADD COLUMN notify_email            BOOLEAN NOT NULL DEFAULT true,
    ADD COLUMN notify_whatsapp         BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN whatsapp_opt_in_at      TIMESTAMPTZ,
    ADD COLUMN whatsapp_opt_in_source  VARCHAR(40),
    ADD COLUMN email_opt_out_at        TIMESTAMPTZ,
    -- Segredo do link "Descadastrar" do rodapé. É a ÚNICA credencial daquele endpoint público: o
    -- associado não tem conta na plataforma (o painel é da operadora), então não há login contra o
    -- qual autenticar o descadastro.
    --
    -- gen_random_uuid() é VOLATILE, então o ADD COLUMN não usa o atalho de default constante do
    -- PG11+: a tabela é reescrita e a função é avaliada POR LINHA. É isso que dá um token distinto a
    -- cada associado já cadastrado — com um default constante, todos compartilhariam o mesmo token e
    -- o índice único abaixo falharia na hora.
    ADD COLUMN unsubscribe_token       UUID NOT NULL DEFAULT gen_random_uuid();

-- Único porque o token é a chave de lookup do endpoint público: duas linhas com o mesmo valor
-- tornariam o descadastro ambíguo, e o índice é o que torna a busca por token barata.
CREATE UNIQUE INDEX idx_customers_unsubscribe_token ON customers (unsubscribe_token);
