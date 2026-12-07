package com.ranny.fotografia.contrato.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

/**
 * Payload da remarcacao de um contrato aceito.
 *
 * <p>Data, horario e local sao dados operacionais: a remarcacao nao cria novo
 * contrato nem exige novo aceite. O motivo e opcional e serve apenas para o
 * historico.
 */
public record RemarcacaoContratoRequest(
        @NotNull(message = "nao pode ser nulo")
        OffsetDateTime dataHoraInicio,

        @NotNull(message = "nao pode ser nulo")
        OffsetDateTime dataHoraFim,

        @NotBlank(message = "nao pode ser vazio")
        @Size(max = 180, message = "deve ter no maximo 180 caracteres")
        String local,

        @Size(max = 1000, message = "deve ter no maximo 1000 caracteres")
        String motivo
) {
}
