-- V26 - Substituicao de contrato aceito.
--
-- Um contrato aceito pode ser substituido por outro quando o cliente troca de
-- pacote ou quando houve erro operacional. O contrato antigo permanece no
-- historico como SUBSTITUIDO e aponta para o novo pelo campo substituido_por_id
-- (criado na V25).

alter table contratos drop constraint contratos_status_aceite_check;

alter table contratos add constraint contratos_status_aceite_check
    check (status_aceite in (
        'RASCUNHO',
        'PENDENTE',
        'ACEITO',
        'EXPIRADO',
        'CANCELADO',
        'SUBSTITUIDO'
    ));
