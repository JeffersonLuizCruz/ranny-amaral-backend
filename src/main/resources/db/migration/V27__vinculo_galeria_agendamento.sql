-- V27 - Vinculo denormalizado entre agendamento e galeria.
--
-- A coluna agendamentos.galeria_id ja existe desde o baseline, mas nunca era
-- preenchida pelo fluxo de criacao da galeria. O backfill corrige os dados
-- existentes; o servico passa a preencher em novas criacoes.

update agendamentos a
set galeria_id = g.id
from galerias g
where g.agendamento_id = a.id
  and a.galeria_id is null;

create index idx_agendamentos_galeria on agendamentos (galeria_id);
