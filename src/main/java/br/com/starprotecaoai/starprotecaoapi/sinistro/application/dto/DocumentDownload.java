package br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto;

import org.springframework.core.io.Resource;

/**
 * Resultado do download de um documento de sinistro — o service valida o escopo e devolve tudo que o
 * controller precisa (sem expor a entidade JPA nem refazer a query do documento na camada de API).
 */
public record DocumentDownload(
        Resource resource,
        String filename,
        String contentType
) {}
