-- V25 - Encerramento de contrato por erro operacional / cancelamento de envio.
--
-- Diferencia o cancelamento comercial (cliente desistiu) do cancelamento do
-- envio de um contrato ainda nao assinado. O segundo caso libera o agendamento
-- para correcao e preserva o contrato no historico.

alter table contratos
    add column motivo_encerramento varchar(1000),
    add column encerrado_em timestamptz,
    add column encerrado_por varchar(120),
    add column substituido_por_id varchar(64);

create index idx_contratos_substituido_por on contratos (substituido_por_id);
