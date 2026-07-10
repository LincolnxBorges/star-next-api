package br.com.starprotecaoai.starprotecaoapi.vehicle.application.service;

import br.com.starprotecaoai.starprotecaoapi.blacklist.application.service.BlacklistService;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.PricingRuleService;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.PricingRule;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupRequest;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.*;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.ExternalApiException;
import br.com.starprotecaoai.starprotecaoapi.vehicle.infrastructure.PowerCrmClient;
import br.com.starprotecaoai.starprotecaoapi.vehicle.infrastructure.WdApiFipeClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class VehicleLookupService {

    private static final Map<VehicleCategory, BigDecimal> FIPE_LIMITS = Map.of(
            VehicleCategory.NORMAL, new BigDecimal("180000"),
            VehicleCategory.ESPECIAL, new BigDecimal("190000"),
            VehicleCategory.UTILITARIO, new BigDecimal("450000"),
            VehicleCategory.MOTO, new BigDecimal("90000")
    );

    private final PowerCrmClient powerCrmClient;
    private final WdApiFipeClient wdApiFipeClient;
    private final BlacklistService blacklistService;
    private final PricingRuleService pricingRuleService;

    public VehicleLookupResponse lookup(UUID tenantId, UUID unitId, VehicleLookupRequest request) {
        String plate = request.plate().toUpperCase().replace("-", "");

        // Step 1: PowerCRM lookup
        PowerCrmClient.PlateResponse powerCrmResponse;
        try {
            powerCrmResponse = powerCrmClient.lookupPlate(plate);
        } catch (ExternalApiException e) {
            log.error("PowerCRM API error for plate {}: {}", plate, e.getMessage());
            return VehicleLookupResponse.error(VehicleLookupError.API_ERROR,
                    "Erro ao consultar dados do veículo", true);
        }

        if (powerCrmResponse == null || !powerCrmResponse.isSuccess()) {
            String errorMsg = powerCrmResponse != null && powerCrmResponse.error() != null
                    ? powerCrmResponse.error() : "Veículo não encontrado";
            return VehicleLookupResponse.error(VehicleLookupError.NOT_FOUND, errorMsg, true);
        }

        // Step 2: WDAPI FIPE lookup
        WdApiFipeClient.WdApiResponse wdApiResponse;
        try {
            wdApiResponse = wdApiFipeClient.lookupPlate(plate);
        } catch (ExternalApiException e) {
            log.error("WDAPI FIPE error for plate {}: {}", plate, e.getMessage());
            return VehicleLookupResponse.error(VehicleLookupError.API_ERROR,
                    "Erro ao consultar valor FIPE", true);
        }

        // Find best FIPE entry (highest score, or matching codFipe from PowerCRM)
        WdApiFipeClient.FipeEntry bestFipeEntry = findBestFipeEntry(wdApiResponse, powerCrmResponse.codFipe());

        if (bestFipeEntry == null || bestFipeEntry.textoValor() == null) {
            return VehicleLookupResponse.error(VehicleLookupError.FIPE_NOT_FOUND,
                    "Valor FIPE não encontrado para este veículo", true);
        }

        BigDecimal fipeValue = parseFipeValue(bestFipeEntry.textoValor());
        if (fipeValue == null || fipeValue.signum() <= 0) {
            return VehicleLookupResponse.error(VehicleLookupError.FIPE_NOT_FOUND,
                    "Valor FIPE inválido para este veículo", true);
        }
        String brand = wdApiResponse.marca() != null ? wdApiResponse.marca() : extractBrand(powerCrmResponse.brand());
        String model = wdApiResponse.modelo() != null ? wdApiResponse.modelo() : extractModel(powerCrmResponse.brand());
        String year = wdApiResponse.anoModelo() != null ? wdApiResponse.anoModelo() : powerCrmResponse.year();
        String fipeCode = bestFipeEntry.codigoFipe() != null ? bestFipeEntry.codigoFipe() : powerCrmResponse.codFipe();
        String fuel = powerCrmResponse.fuel() != null ? powerCrmResponse.fuel() : bestFipeEntry.combustivel();
        String color = powerCrmResponse.color() != null ? powerCrmResponse.color() : wdApiResponse.cor();

        // Step 3: Blacklist check
        if (blacklistService.isBlacklisted(unitId, brand, model)) {
            VehicleResponse vehicleInfo = new VehicleResponse(plate, brand, model, year,
                    fipeValue, fipeCode, fuel, color, null, request.usageType());
            return VehicleLookupResponse.errorWithVehicle(VehicleLookupError.BLACKLISTED,
                    "Veículo está na lista de restrições", false, vehicleInfo);
        }

        // Step 4: Determine category
        String vehicleType = powerCrmResponse.vehicleType();
        VehicleCategory category = determineCategory(vehicleType, request.clientCategory(), request.usageType());

        // Step 5: FIPE limit check
        BigDecimal fipeLimit = FIPE_LIMITS.get(category);
        if (fipeValue.compareTo(fipeLimit) > 0) {
            VehicleResponse vehicleInfo = new VehicleResponse(plate, brand, model, year,
                    fipeValue, fipeCode, fuel, color, category, request.usageType());
            return VehicleLookupResponse.errorWithVehicle(VehicleLookupError.OVER_LIMIT,
                    "Valor FIPE acima do limite para a categoria " + category, true, vehicleInfo);
        }

        // Step 6: Find matching pricing rule
        Optional<PricingRule> matchingRule = pricingRuleService.findMatchingRule(unitId, category, fipeValue);
        VehicleResponse vehicleInfo = new VehicleResponse(plate, brand, model, year,
                fipeValue, fipeCode, fuel, color, category, request.usageType());

        if (matchingRule.isEmpty()) {
            return VehicleLookupResponse.errorWithVehicle(VehicleLookupError.FIPE_NOT_FOUND,
                    "Nenhuma regra de preço encontrada para esta categoria e valor", true, vehicleInfo);
        }

        // Step 7: Calculate pricing
        PricingCalculationResult pricing = pricingRuleService.calculatePricing(tenantId, matchingRule.get(), fipeValue);

        return VehicleLookupResponse.success(vehicleInfo, pricing);
    }

    private WdApiFipeClient.FipeEntry findBestFipeEntry(WdApiFipeClient.WdApiResponse response, String codFipe) {
        if (response == null || response.fipe() == null || response.fipe().dados() == null || response.fipe().dados().isEmpty()) {
            return null;
        }

        // Try to find exact match by codFipe from PowerCRM
        if (codFipe != null) {
            Optional<WdApiFipeClient.FipeEntry> exactMatch = response.fipe().dados().stream()
                    .filter(e -> codFipe.equals(e.codigoFipe()))
                    .findFirst();
            if (exactMatch.isPresent()) {
                return exactMatch.get();
            }
        }

        // Fallback: highest score
        return response.fipe().dados().stream()
                .max(Comparator.comparingInt(WdApiFipeClient.FipeEntry::score))
                .orElse(null);
    }

    private String extractBrand(String brandFull) {
        if (brandFull == null || brandFull.isBlank()) return "";
        String[] parts = brandFull.split("\\s+", 2);
        return parts[0];
    }

    private String extractModel(String brandFull) {
        if (brandFull == null || brandFull.isBlank()) return "";
        String[] parts = brandFull.split("\\s+", 2);
        return parts.length > 1 ? parts[1] : "";
    }

    VehicleCategory determineCategory(String vehicleType, ClientCategory clientCategory, UsageType usageType) {
        if (vehicleType != null) {
            String type = vehicleType.toUpperCase();
            if (type.contains("MOTOCICLETA") || type.contains("MOTO")) {
                return VehicleCategory.MOTO;
            }
            if (type.contains("CAMINHAO") || type.contains("CAMINHÃO")) {
                return VehicleCategory.UTILITARIO;
            }
        }

        if (clientCategory == ClientCategory.MOTO) return VehicleCategory.MOTO;
        if (clientCategory == ClientCategory.UTILITARIO) return VehicleCategory.UTILITARIO;
        if (usageType == UsageType.COMERCIAL) return VehicleCategory.ESPECIAL;

        return VehicleCategory.NORMAL;
    }

    /**
     * Converte "R$ 42.540,00" → 42540.00. Retorna {@code null} (em vez do antigo {@code ZERO}) quando o
     * valor está em branco ou num formato inesperado — o ZERO silencioso passava no limite de categoria e
     * casava uma regra de preço com faixa iniciando em 0, gerando cotação sobre R$ 0,00. O caller trata
     * {@code null}/não-positivo como {@code FIPE_NOT_FOUND}.
     */
    static BigDecimal parseFipeValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String cleaned = value
                .replace("R$", "")
                .replace(" ", "")
                .replace(".", "")
                .replace(",", ".");
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            log.warn("Valor FIPE em formato inesperado, ignorando: '{}'", value);
            return null;
        }
    }
}
