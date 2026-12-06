package com.ranny.fotografia.shared.events;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Publicado quando um contrato e encerrado por correcao operacional e o
 * agendamento precisa ser liberado.
 *
 * <p>O payload e compacto para caber no outbox do Spring Modulith.
 */
public record ContratoDesvinculadoEvent(
        @JsonProperty("c") String contratoId,
        @JsonProperty("a") String agendamentoId
) {
}
