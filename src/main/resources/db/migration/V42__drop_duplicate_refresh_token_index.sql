-- A coluna token_hash já tem índice único implícito pela constraint UNIQUE (V6);
-- o índice idx_rt_token_hash é redundante e só ocupa espaço/tempo de escrita.
DROP INDEX IF EXISTS idx_rt_token_hash;
