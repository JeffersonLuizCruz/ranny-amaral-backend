package com.ranny.fotografia.agenda.service;

import com.ranny.fotografia.agenda.AgendaComando;
import com.ranny.fotografia.agenda.model.Agendamento;
import com.ranny.fotografia.agenda.model.CondicoesPacote;
import com.ranny.fotografia.agenda.model.PromocaoAplicada;
import com.ranny.fotografia.agenda.model.StatusAgendamento;
import com.ranny.fotografia.agenda.repository.AgendamentoRepository;
import com.ranny.fotografia.shared.exception.RecursoNaoEncontradoException;
import com.ranny.fotografia.shared.exception.RegraDeNegocioException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Implementacao da porta de comandos da agenda. */
@Service
public class AgendaComandoService implements AgendaComando {

    private final AgendamentoRepository agendamentoRepository;

    public AgendaComandoService(AgendamentoRepository agendamentoRepository) {
        this.agendamentoRepository = agendamentoRepository;
    }

    @Override
    @Transactional
    public void aplicarSubstituicao(SubstituicaoContrato comando) {
        Agendamento agendamento = agendamentoRepository.findById(comando.agendamentoId())
                .orElseThrow(() -> new RecursoNaoEncontradoException(
                        "Agendamento", comando.agendamentoId()));

        if (agendamento.getStatus() == StatusAgendamento.REALIZADO
                || agendamento.getStatus() == StatusAgendamento.CANCELADO) {
            throw new RegraDeNegocioException("AGENDAMENTO_NAO_SUBSTITUIVEL",
                    "O agendamento nao esta em um estado que permita substituicao de contrato.");
        }
        if (agendamento.getContratoId() != null
                && !agendamento.getContratoId().equals(comando.contratoAnteriorId())) {
            throw new RegraDeNegocioException("AGENDAMENTO_CONTRATO_DIVERGENTE",
                    "O agendamento foi alterado por outra operacao. Recarregue e tente novamente.");
        }

        CondicoesResumo resumo = comando.condicoes();
        PromocaoAplicada promocao = resumo.promocaoValor() == null ? null
                : PromocaoAplicada.de(resumo.promocaoValor(), resumo.promocaoRotulo());
        CondicoesPacote condicoes = CondicoesPacote.de(
                resumo.fotosInclusas(),
                resumo.fotosProntasInclusas(),
                resumo.videosInclusos(),
                resumo.valorFotoExtra(),
                resumo.valorTabela(),
                resumo.faixasFotoExtra(),
                promocao);

        agendamento.substituirContrato(
                comando.novoContratoId(),
                comando.pacoteId(),
                comando.valorAcordado(),
                comando.valorEntrada(),
                comando.percentualEntrada(),
                comando.pagamentoEntrada(),
                comando.pagamentoFinal(),
                condicoes);
    }
}
