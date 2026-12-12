package com.ranny.fotografia.agenda.service;

import com.ranny.fotografia.agenda.repository.IdempotenciaAgendamentoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** Remove chaves de idempotencia expiradas da criacao de agendamentos. */
@Component
public class IdempotenciaAgendamentoJob {

    private static final Logger log = LoggerFactory.getLogger(IdempotenciaAgendamentoJob.class);

    private final IdempotenciaAgendamentoRepository repository;

    public IdempotenciaAgendamentoJob(IdempotenciaAgendamentoRepository repository) {
        this.repository = repository;
    }

    @Scheduled(cron = "${app.agenda.idempotencia-limpeza-cron:0 30 3 * * *}",
            zone = "America/Sao_Paulo")
    @Transactional
    public void executar() {
        int removidas = repository.deleteExpirados(Instant.now());
        if (removidas > 0) {
            log.info("{} chave(s) de idempotencia expirada(s) removida(s).", removidas);
        }
    }
}
