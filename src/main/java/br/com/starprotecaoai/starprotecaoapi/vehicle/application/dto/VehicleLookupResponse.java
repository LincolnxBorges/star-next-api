package br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto;

import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleLookupError;

public record VehicleLookupResponse(
        boolean success,
        VehicleLookupError error,
        String errorMessage,
        boolean saveAsLead,
        VehicleResponse vehicle,
        PricingCalculationResult pricing
) {
    public static VehicleLookupResponse success(VehicleResponse vehicle, PricingCalculationResult pricing) {
        return new VehicleLookupResponse(true, null, null, false, vehicle, pricing);
    }

    public static VehicleLookupResponse error(VehicleLookupError error, String message, boolean saveAsLead) {
        return new VehicleLookupResponse(false, error, message, saveAsLead, null, null);
    }

    public static VehicleLookupResponse errorWithVehicle(VehicleLookupError error, String message,
                                                          boolean saveAsLead, VehicleResponse vehicle) {
        return new VehicleLookupResponse(false, error, message, saveAsLead, vehicle, null);
    }
}
