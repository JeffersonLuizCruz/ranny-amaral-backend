package com.ranny.fotografia.agenda;

import java.util.Optional;

/**
 * Porta de consulta do contrato vinculado ao agendamento.
 *
 * <p>A agenda usa esta porta para impedir que um ensaio seja alterado enquanto o
 * contrato ainda tem uma proposta ativa (link pendente/expirado) ou ja foi
 * aceito. A implementacao vive no modulo {@code contrato}, que ja depende da
 * agenda; assim nao ha ciclo de modulos.
 */
public interface ContratoDoAgendamentoConsulta {

    Optional<BloqueioEdicao> bloqueioParaEdicao(String agendamentoId);

    record BloqueioEdicao(String codigo, String mensagem) {
    }
}
