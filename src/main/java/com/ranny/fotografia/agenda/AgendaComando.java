package com.ranny.fotografia.agenda;

import com.ranny.fotografia.shared.model.FaixaFotoExtraSnapshot;
import com.ranny.fotografia.shared.model.PagamentoEntrada;
import com.ranny.fotografia.shared.model.PagamentoSaldo;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Porta publica de comandos da agenda.
 *
 * <p>Diferente de {@link AgendamentoConsulta}, este contrato altera o
 * agendamento. Ele existe para a substituicao de contrato, que precisa manter o
 * mesmo ensaio (galeria, historico e id) mas trocar pacote, valores e contrato
 * em uma unica transacao.
 */
public interface AgendaComando {

    void aplicarSubstituicao(SubstituicaoContrato comando);

    void aplicarRemarcacao(Remarcacao comando);

    /** Liga a galeria criada ao ensaio, sem alterar o restante do agendamento. */
    void vincularGaleria(String agendamentoId, String galeriaId);

    record SubstituicaoContrato(
            String agendamentoId,
            String contratoAnteriorId,
            String novoContratoId,
            String pacoteId,
            BigDecimal valorAcordado,
            BigDecimal valorEntrada,
            BigDecimal percentualEntrada,
            OffsetDateTime dataHoraInicio,
            OffsetDateTime dataHoraFim,
            String local,
            PagamentoEntrada pagamentoEntrada,
            PagamentoSaldo pagamentoFinal,
            CondicoesResumo condicoes
    ) {
    }

    record Remarcacao(
            String agendamentoId,
            String contratoId,
            OffsetDateTime dataHoraInicio,
            OffsetDateTime dataHoraFim,
            String local
    ) {
    }

    record CondicoesResumo(
            int fotosInclusas,
            int fotosProntasInclusas,
            int videosInclusos,
            BigDecimal valorFotoExtra,
            BigDecimal valorTabela,
            List<FaixaFotoExtraSnapshot> faixasFotoExtra,
            BigDecimal promocaoValor,
            String promocaoRotulo
    ) {
        public CondicoesResumo {
            faixasFotoExtra = faixasFotoExtra == null ? List.of() : List.copyOf(faixasFotoExtra);
        }
    }
}
