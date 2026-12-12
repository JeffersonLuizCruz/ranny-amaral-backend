package com.ranny.fotografia.agenda.repository;

import com.ranny.fotografia.agenda.model.IdempotenciaAgendamento;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface IdempotenciaAgendamentoRepository
        extends JpaRepository<IdempotenciaAgendamento, String> {

    Optional<IdempotenciaAgendamento> findByChaveAndExpiraEmAfter(String chave, Instant agora);

    @Modifying
    @Query("delete from IdempotenciaAgendamento i where i.expiraEm < :limite")
    int deleteExpirados(@Param("limite") Instant limite);
}
