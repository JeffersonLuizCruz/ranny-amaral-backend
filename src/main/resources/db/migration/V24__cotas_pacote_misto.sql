-- V24 - Cotas de fotos do pacote misto.
--
-- O pacote passa a distinguir quantas fotos inclusas sao entregues ja editadas
-- (PRONTA) e quantas passam pela selecao/edicao. O total continua em
-- quantidade_fotos_inclusas; fotos_prontas_inclusas e um subconjunto dele.
-- O valor 0 preserva o comportamento anterior (todas selecionaveis).

alter table pacotes
    add column quantidade_fotos_prontas_inclusas integer not null default 0;

alter table pacotes
    add constraint pacotes_fotos_prontas_check
    check (quantidade_fotos_prontas_inclusas >= 0
        and quantidade_fotos_prontas_inclusas <= quantidade_fotos_inclusas);

alter table agendamentos
    add column cond_fotos_prontas_inclusas integer not null default 0;

alter table agendamentos
    add constraint agendamentos_fotos_prontas_check
    check (cond_fotos_prontas_inclusas >= 0
        and cond_fotos_prontas_inclusas <= coalesce(cond_fotos_inclusas, 0));

alter table galerias
    add column fotos_prontas_inclusas integer not null default 0;

alter table galerias
    add column cotas_entrega_definidas boolean not null default false;

alter table galerias
    add constraint galerias_fotos_prontas_check
    check (fotos_prontas_inclusas >= 0
        and fotos_prontas_inclusas <= fotos_inclusas);

-- Contadores por categoria na selecao. O total continua em fotos_selecionadas.
alter table selecoes_galeria
    add column fotos_edicao_selecionadas integer not null default 0;

alter table selecoes_galeria
    add column fotos_prontas_selecionadas integer not null default 0;

alter table selecoes_galeria
    add column fotos_extras_edicao integer not null default 0;

alter table selecoes_galeria
    add column fotos_extras_prontas integer not null default 0;

-- Backfill das selecoes historicas pela finalidade congelada da midia.
update selecoes_galeria s
set fotos_edicao_selecionadas = coalesce((
        select count(*)
        from selecao_itens i
        join midias_galeria m on m.id = i.midia_id
        where i.selecao_id = s.id
          and i.tipo = 'FOTO'
          and m.finalidade = 'EDICAO'
    ), 0),
    fotos_prontas_selecionadas = coalesce((
        select count(*)
        from selecao_itens i
        join midias_galeria m on m.id = i.midia_id
        where i.selecao_id = s.id
          and i.tipo = 'FOTO'
          and m.finalidade = 'PRONTA'
    ), 0);

-- A distincao de extras por categoria so existe a partir desta versao;
-- selecoes antigas ficam com o total em fotos_edicao_selecionadas e zero extras.
update selecoes_galeria
set fotos_extras_edicao = fotos_extras
where fotos_extras > 0;

alter table selecao_itens
    add column finalidade varchar(20);

alter table selecao_itens
    add column extra boolean not null default false;

update selecao_itens i
set finalidade = m.finalidade
from midias_galeria m
where m.id = i.midia_id
  and i.tipo = 'FOTO';

create index idx_selecao_itens_finalidade
    on selecao_itens (selecao_id, finalidade);
