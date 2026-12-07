package com.ranny.fotografia.contrato.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

/** Payload da substituicao de contrato aceito. */
public record SubstituicaoContratoRequest(
        @NotBlank(message = "nao pode ser vazio")
        @Size(max = 1000, message = "deve ter no maximo 1000 caracteres")
        String motivo,

        @NotNull(message = "nao pode ser nulo")
        @Valid
        ContratoRequest novoContrato,

        OffsetDateTime dataHoraInicio,
        OffsetDateTime dataHoraFim,

        @Size(max = 180, message = "deve ter no maximo 180 caracteres")
        String local
) {
}
