package br.com.starprotecaoai.starprotecaoapi.shared.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerAddressRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CreateQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.QuotationResponse;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationService;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.PublicQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.UnitPublicResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupRequest;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleLookupService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Orquestra o funil público (sem auth): resolve a unidade ATIVA, recomputa veículo + pricing no
 * servidor e delega a criação da cotação. Mantém o {@code PublicController} fino (só delegação),
 * no padrão do projeto, e centraliza a checagem de {@code active} — desativar a filial fecha o funil.
 */
@Service
@RequiredArgsConstructor
public class PublicQuotationService {

    private final UnitRepository unitRepository;
    private final QuotationService quotationService;
    private final VehicleLookupService vehicleLookupService;

    @Transactional(readOnly = true)
    public UnitPublicResponse getUnitBySlug(String slug) {
        Unit unit = unitRepository.findBySlugAndActive(slug, true)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada"));

        Tenant tenant = unit.getTenant();
        return new UnitPublicResponse(
                unit.getId(), unit.getSlug(), unit.getName(),
                tenant.getId(), tenant.getName(), tenant.getLogoUrl(), tenant.getPrimaryColor());
    }

    @Transactional(readOnly = true)
    public VehicleLookupResponse lookupVehicle(UUID unitId, VehicleLookupRequest request) {
        Unit unit = resolveActiveUnit(unitId);
        return vehicleLookupService.lookup(unit.getTenant().getId(), unitId, request);
    }

    @Transactional
    public QuotationResponse createQuotation(UUID unitId, PublicQuotationRequest request) {
        Unit unit = resolveActiveUnit(unitId);
        UUID tenantId = unit.getTenant().getId();

        // Recalcula veículo + pricing no servidor a partir da placa (FIPE, blacklist, limite, regra).
        // NUNCA confiar em fipeValue/monthlyFee/adesão do payload público — tudo é reautorizado aqui.
        VehicleLookupResponse lookup = vehicleLookupService.lookup(tenantId, unitId,
                new VehicleLookupRequest(request.plate(), request.clientCategory(), request.usageType()));
        if (!lookup.success()) {
            throw new IllegalArgumentException(lookup.errorMessage() != null
                    ? lookup.errorMessage() : "Não foi possível cotar este veículo");
        }
        VehicleResponse vehicle = lookup.vehicle();
        PricingCalculationResult pricing = lookup.pricing();

        CreateQuotationRequest quotationRequest = new CreateQuotationRequest(
                request.customerName(),
                // Placeholder ÚNICO por lead sem e-mail: um e-mail fixo colapsaria todos os leads sem
                // e-mail da unidade num só Customer (o find-or-create casaria o mesmo registro).
                request.customerEmail() != null
                        ? request.customerEmail()
                        : "lead+" + UUID.randomUUID() + "@semcadastro.com",
                request.customerPhone(),
                null,
                new CreateCustomerAddressRequest(
                        request.cep(), request.street(), request.number(),
                        request.complement(), request.neighborhood(),
                        request.city(), request.state()),
                vehicle.plate(), vehicle.brand(), vehicle.model(), vehicle.year(),
                vehicle.fipeValue(), vehicle.fipeCode(), vehicle.fuel(), vehicle.color(),
                vehicle.category(), request.usageType(),
                pricing.monthlyFee(), pricing.participationQuota(),
                pricing.adesao(), pricing.adesaoComDesconto(),
                null, null
        );

        return quotationService.create(tenantId, unitId, null, quotationRequest);
    }

    /** Resolve a unidade apenas se estiver ATIVA — desativar a filial fecha o funil público (404). */
    private Unit resolveActiveUnit(UUID unitId) {
        return unitRepository.findByIdAndActive(unitId, true)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada"));
    }
}
