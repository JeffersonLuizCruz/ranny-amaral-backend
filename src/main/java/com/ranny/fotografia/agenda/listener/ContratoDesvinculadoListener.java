package com.ranny.fotografia.agenda.listener;

import com.ranny.fotografia.agenda.model.StatusAgendamento;
import com.ranny.fotografia.agenda.repository.AgendamentoRepository;
import com.ranny.fotografia.shared.events.ContratoDesvinculadoEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Libera o agendamento quando um contrato e encerrado por erro operacional.
 *
 * <p>O contrato permanece no historico como cancelado; apenas o vinculo com a
 * agenda e removido. Se o ensaio estava cancelado, volta para reservado para
 * que a equipe possa corrigir os dados e emitir o novo contrato.
 */
@Component
public class ContratoDesvinculadoListener {

    private static final Logger log = LoggerFactory.getLogger(ContratoDesvinculadoListener.class);

    private final AgendamentoRepository agendamentoRepository;

    public ContratoDesvinculadoListener(AgendamentoRepository agendamentoRepository) {
        this.agendamentoRepository = agendamentoRepository;
    }

    @ApplicationModuleListener
    public void aoDesvincular(ContratoDesvinculadoEvent evento) {
        if (evento.agendamentoId() == null || evento.agendamentoId().isBlank()) {
            return;
        }
        agendamentoRepository.findById(evento.agendamentoId()).ifPresent(agendamento -> {
            if (!evento.contratoId().equals(agendamento.getContratoId())) {
                return;
            }
            agendamento.desvincularContrato();
            if (agendamento.getStatus() == StatusAgendamento.CANCELADO) {
                agendamento.alterarStatus(StatusAgendamento.RESERVADO);
            }
            log.debug("Agendamento {} desvinculado do contrato {}", agendamento.getId(), evento.contratoId());
        });
    }
}
