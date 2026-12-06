package com.ranny.fotografia.contrato.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Motivo obrigatorio para cancelar o envio de um contrato nao assinado. */
public record CancelamentoEnvioRequest(
        @NotBlank(message = "nao pode ser vazio")
        @Size(max = 1000, message = "deve ter no maximo 1000 caracteres")
        String motivo
) {
}
