package com.ranny.fotografia.agenda.service;

import com.ranny.fotografia.agenda.AgendaComando;
import com.ranny.fotografia.agenda.model.Agendamento;
import com.ranny.fotografia.agenda.model.CondicoesPacote;
import com.ranny.fotografia.agenda.model.PromocaoAplicada;
import com.ranny.fotografia.agenda.model.StatusAgendamento;
import com.ranny.fotografia.agenda.repository.AgendamentoRepository;
import com.ranny.fotografia.agenda.repository.BloqueioAgendaRepository;
import com.ranny.fotografia.shared.exception.RecursoNaoEncontradoException;
import com.ranny.fotografia.shared.exception.RegraDeNegocioException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Implementacao da porta de comandos da agenda. */
@Service
public class AgendaComandoService implements AgendaComando {

    private final AgendamentoRepository agendamentoRepository;
    private final BloqueioAgendaRepository bloqueioAgendaRepository;

    public AgendaComandoService(AgendamentoRepository agendamentoRepository,
                                BloqueioAgendaRepository bloqueioAgendaRepository) {
        this.agendamentoRepository = agendamentoRepository;
        this.bloqueioAgendaRepository = bloqueioAgendaRepository;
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
        if (comando.dataHoraInicio() == null || comando.dataHoraFim() == null
                || !comando.dataHoraFim().isAfter(comando.dataHoraInicio())) {
            throw new RegraDeNegocioException("PERIODO_INVALIDO",
                    "O fim do ensaio deve ser depois do inicio.");
        }
        if (comando.local() == null || comando.local().isBlank()) {
            throw new RegraDeNegocioException("LOCAL_OBRIGATORIO",
                    "Informe o local do ensaio.");
        }
        if (bloqueioAgendaRepository.existsByInicioLessThanAndFimGreaterThan(
                comando.dataHoraFim(), comando.dataHoraInicio())) {
            throw new RegraDeNegocioException("HORARIO_BLOQUEADO",
                    "Este horario esta bloqueado pela equipe. Escolha outro periodo.");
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
                comando.dataHoraInicio(),
                comando.dataHoraFim(),
                comando.local().trim(),
                comando.pagamentoEntrada(),
                comando.pagamentoFinal(),
                condicoes);
    }

    @Override
    @Transactional
    public void aplicarRemarcacao(Remarcacao comando) {
        Agendamento agendamento = agendamentoRepository.findById(comando.agendamentoId())
                .orElseThrow(() -> new RecursoNaoEncontradoException(
                        "Agendamento", comando.agendamentoId()));

        if (agendamento.getStatus() == StatusAgendamento.REALIZADO
                || agendamento.getStatus() == StatusAgendamento.CANCELADO) {
            throw new RegraDeNegocioException("AGENDAMENTO_NAO_REMARCAREL",
                    "O agendamento nao esta em um estado que permita remarcacao.");
        }
        if (agendamento.getContratoId() != null
                && !agendamento.getContratoId().equals(comando.contratoId())) {
            throw new RegraDeNegocioException("AGENDAMENTO_CONTRATO_DIVERGENTE",
                    "O agendamento foi alterado por outra operacao. Recarregue e tente novamente.");
        }
        if (comando.dataHoraInicio() == null || comando.dataHoraFim() == null
                || !comando.dataHoraFim().isAfter(comando.dataHoraInicio())) {
            throw new RegraDeNegocioException("PERIODO_INVALIDO",
                    "O fim do ensaio deve ser depois do inicio.");
        }
        if (comando.local() == null || comando.local().isBlank()) {
            throw new RegraDeNegocioException("LOCAL_OBRIGATORIO",
                    "Informe o local do ensaio.");
        }
        if (bloqueioAgendaRepository.existsByInicioLessThanAndFimGreaterThan(
                comando.dataHoraFim(), comando.dataHoraInicio())) {
            throw new RegraDeNegocioException("HORARIO_BLOQUEADO",
                    "Este horario esta bloqueado pela equipe. Escolha outro periodo.");
        }

        if (agendamento.getContratoId() == null) {
            agendamento.vincularContrato(comando.contratoId());
        }
        agendamento.remarcar(
                comando.dataHoraInicio(),
                comando.dataHoraFim(),
                comando.local().trim());
    }

    @Override
    @Transactional
    public void vincularGaleria(String agendamentoId, String galeriaId) {
        Agendamento agendamento = agendamentoRepository.findById(agendamentoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException(
                        "Agendamento", agendamentoId));
        agendamento.vincularGaleria(galeriaId);
    }
}
