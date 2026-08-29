package br.com.starprotecaoai.starprotecaoapi.shared.util;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.entity.Vehicle;

import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Compõe o descritivo humano de um veículo — {@code "Honda Civic EXL 2021"}.
 *
 * <p>Existe para não repetir a concatenação em cada publicador de evento. Marca, modelo e ano são
 * nuláveis em {@code Vehicle} (o lookup FIPE nem sempre resolve os três), então juntar às cegas
 * produziria {@code "null null 2021"} no corpo de um e-mail enviado ao associado.
 */
public final class VehicleDescriptions {

    private VehicleDescriptions() {}

    /** @return o descritivo, ou {@code null} se nenhum dos três campos estiver preenchido. */
    public static String describe(Vehicle vehicle) {
        if (vehicle == null) {
            return null;
        }
        String description = Stream.of(vehicle.getBrand(), vehicle.getModel(), vehicle.getYear())
                .filter(part -> part != null && !part.isBlank())
                .map(String::trim)
                .collect(Collectors.joining(" "));
        return description.isBlank() ? null : description;
    }
}
