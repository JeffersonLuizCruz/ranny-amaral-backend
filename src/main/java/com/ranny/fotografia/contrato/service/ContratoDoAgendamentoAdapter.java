package com.ranny.fotografia.contrato.service;

import com.ranny.fotografia.agenda.ContratoDoAgendamentoConsulta;
import com.ranny.fotografia.contrato.model.Contrato;
import com.ranny.fotografia.contrato.repository.ContratoRepository;
import com.ranny.fotografia.shared.model.PagamentoStatus;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Adapter da porta consultada pela agenda.
 *
 * <p>Depende apenas do repositorio de contratos para nao criar ciclo de beans
 * com {@code AgendaService} (que por sua vez e consumido pelo modulo contrato).
 */
@Service
public class ContratoDoAgendamentoAdapter implements ContratoDoAgendamentoConsulta {

    private final ContratoRepository contratoRepository;

    public ContratoDoAgendamentoAdapter(ContratoRepository contratoRepository) {
        this.contratoRepository = contratoRepository;
    }

    @Override
    public Optional<BloqueioEdicao> bloqueioParaEdicao(String agendamentoId) {
        if (agendamentoId == null || agendamentoId.isBlank()) {
            return Optional.empty();
        }
        return contratoRepository.findFirstByAgendamentoIdOrderByDataEmissaoDesc(agendamentoId)
                .flatMap(this::bloqueio);
    }

    private Optional<BloqueioEdicao> bloqueio(Contrato contrato) {
        return switch (contrato.getStatusAceite()) {
            case ACEITO -> Optional.of(new BloqueioEdicao("CONTRATO_ACEITO",
                    "Contrato aceito nao permite editar o ensaio. Use a substituicao de contrato."));
            case SUBSTITUIDO -> Optional.of(new BloqueioEdicao("CONTRATO_SUBSTITUIDO",
                    "Contrato substituido nao permite editar o ensaio."));
            case CANCELADO -> Optional.of(new BloqueioEdicao("CONTRATO_CANCELADO",
                    "Contrato cancelado nao permite editar o ensaio."));
            case RASCUNHO -> pagamentoConfirmado(contrato)
                    ? Optional.of(pagamentoConfirmadoBloqueio())
                    : Optional.empty();
            case PENDENTE, EXPIRADO -> pagamentoConfirmado(contrato)
                    ? Optional.of(pagamentoConfirmadoBloqueio())
                    : Optional.of(new BloqueioEdicao("CONTRATO_PENDENTE_NAO_EDITAVEL",
                            "Atualize a proposta do contrato antes de alterar o ensaio."));
        };
    }

    private static boolean pagamentoConfirmado(Contrato contrato) {
        return (contrato.getPagamento() != null
                && contrato.getPagamento().getStatus() == PagamentoStatus.CONFIRMADO)
                || (contrato.getPagamentoFinal() != null
                && contrato.getPagamentoFinal().getStatus() == PagamentoStatus.CONFIRMADO);
    }

    private static BloqueioEdicao pagamentoConfirmadoBloqueio() {
        return new BloqueioEdicao("CONTRATO_COM_PAGAMENTO",
                "O contrato possui pagamento confirmado. Registre estorno ou credito antes de alterar o ensaio.");
    }
}
