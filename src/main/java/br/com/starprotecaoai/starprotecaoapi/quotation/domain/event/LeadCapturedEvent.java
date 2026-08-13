package br.com.starprotecaoai.starprotecaoapi.quotation.domain.event;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleLookupError;

import java.util.UUID;

/**
 * Publicado quando a landing captura um contato que <b>não pôde ser cotado</b>.
 *
 * <h2>Extensão deliberada ao plano da Fase 2</h2>
 * O plano previa notificar o vendedor só na criação de cotação, porque a entidade {@code Lead} ainda
 * não existia quando ele foi escrito. Mas o lead é justamente o caso em que o vendedor <b>mais</b>
 * precisa do aviso: não há cotação para aparecer no funil, a promessa feita ao visitante foi "um
 * vendedor entrará em contato", e sem notificação essa promessa depende de alguém abrir a tela de leads
 * por conta própria. Notificar só a cotação cumpriria o item pela metade.
 *
 * <p>{@code sellerId} é <b>nulável</b>, ao contrário de {@link QuotationCreatedEvent}: unidade sem
 * ninguém na fila do round-robin ainda captura o lead. Sem vendedor não há a quem notificar — o
 * listener ignora o evento e o lead fica visível no painel para quem estiver disponível.
 */
public record LeadCapturedEvent(
        UUID leadId,
        String vehiclePlate,
        String customerName,
        String customerPhone,
        VehicleLookupError lookupError,
        UUID sellerId,
        String sellerName,
        String sellerEmail,
        String sellerPhone,
        boolean sellerNotifyEmail,
        boolean sellerNotifyWhatsapp,
        QuotationSource source,
        UUID tenantId,
        UUID unitId
) {}
