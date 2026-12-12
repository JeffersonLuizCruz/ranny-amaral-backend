package com.ranny.fotografia.agenda.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Registra a chave de idempotencia de uma criacao de agendamento.
 *
 * <p>O cliente envia {@code Idempotency-Key} no POST. Repeticoes da mesma
 * chave devolvem o agendamento ja criado em vez de gerar uma duplicata.
 * A chave expira para nao crescer indefinidamente.
 */
@Entity
@Table(name = "agendamento_idempotencia")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IdempotenciaAgendamento {

    @Id
    @Column(length = 100)
    private String chave;

    @Column(name = "agendamento_id", nullable = false, length = 64)
    private String agendamentoId;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm;

    @Column(name = "expira_em", nullable = false)
    private Instant expiraEm;

    public static IdempotenciaAgendamento de(String chave, String agendamentoId,
                                             Instant criadoEm, Instant expiraEm) {
        IdempotenciaAgendamento registro = new IdempotenciaAgendamento();
        registro.chave = chave;
        registro.agendamentoId = agendamentoId;
        registro.criadoEm = criadoEm;
        registro.expiraEm = expiraEm;
        return registro;
    }
}
