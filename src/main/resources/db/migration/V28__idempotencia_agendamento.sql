-- Idempotencia da criacao de agendamentos.
--
-- O frontend envia Idempotency-Key no POST /agenda. Repeticoes da mesma chave
-- (clique duplo, retry de rede) devolvem o mesmo agendamento em vez de criar
-- uma reserva duplicada. A FK com ON DELETE CASCADE evita chave apontando para
-- agendamento removido.
create table agendamento_idempotencia (
    chave varchar(100) not null,
    agendamento_id varchar(64) not null,
    criado_em timestamp(6) with time zone not null,
    expira_em timestamp(6) with time zone not null,
    constraint agendamento_idempotencia_pkey primary key (chave),
    constraint fk_agendamento_idempotencia_agendamento
        foreign key (agendamento_id) references agendamentos (id) on delete cascade
);

create index idx_agendamento_idempotencia_expira
    on agendamento_idempotencia (expira_em);
