package com.ranny.fotografia.contrato.service;

import com.ranny.fotografia.agenda.AgendamentoConsulta;
import com.ranny.fotografia.agenda.AgendamentoConsulta.ResumoAgendamento;
import com.ranny.fotografia.cliente.ClienteConsulta;
import com.ranny.fotografia.cliente.ClienteResumo;
import com.ranny.fotografia.contrato.model.EstudioConfig;
import com.ranny.fotografia.contrato.model.documento.ContratoSnapshot;
import com.ranny.fotografia.pacote.PacoteConsulta;
import com.ranny.fotografia.pacote.PacoteResumo;
import com.ranny.fotografia.shared.exception.RegraDeNegocioException;
import com.ranny.fotografia.shared.exception.RecursoNaoEncontradoException;
import com.ranny.fotografia.shared.model.FaixaFotoExtraSnapshot;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * PATTERN: Builder / Assembler + Anti-Corruption Layer.
 *
 * <p>Monta o snapshot do contrato a partir das APIs publicas de cliente, pacote
 * e agenda, traduzindo os modelos de cada modulo para o documento imutavel do
 * contrato. E a camada anti-corrupcao que impede o contrato de depender das
 * entidades internas dos outros modulos.
 *
 * <p>Beneficios: se agenda ou pacote mudarem seu modelo, apenas o assembler e
 * afetado; o snapshot continua estavel para o juridico.
 */
@Component
public class SnapshotFactory {

    private final ClienteConsulta clienteConsulta;
    private final PacoteConsulta pacoteConsulta;
    private final AgendamentoConsulta agendamentoConsulta;
    private final EstudioService estudioService;

    public SnapshotFactory(ClienteConsulta clienteConsulta,
                           PacoteConsulta pacoteConsulta,
                           AgendamentoConsulta agendamentoConsulta,
                           EstudioService estudioService) {
        this.clienteConsulta = clienteConsulta;
        this.pacoteConsulta = pacoteConsulta;
        this.agendamentoConsulta = agendamentoConsulta;
        this.estudioService = estudioService;
    }

    /**
     * Usa o snapshot enviado pelo frontend quando ele existe (permite revisao
     * manual) ou monta um novo a partir dos dados atuais.
     */
    public ContratoSnapshot montar(ContratoSnapshot informado, String clienteId,
                                   String agendamentoId, String pacoteId, int modeloVersao) {
        return montar(informado, clienteId, agendamentoId, pacoteId, modeloVersao, null);
    }

    public ContratoSnapshot montar(ContratoSnapshot informado, String clienteId,
                                   String agendamentoId, String pacoteId, int modeloVersao,
                                   java.math.BigDecimal valorAcordado) {
        if (informado != null) {
            return informado;
        }
        Instant agora = Instant.now();
        ResumoAgendamento agendamento = agendamentoId == null || agendamentoId.isBlank()
                ? null
                : agendamentoConsulta.buscar(agendamentoId)
                        .orElseThrow(() -> new RecursoNaoEncontradoException("Agendamento", agendamentoId));

        String clienteResolvido = clienteId != null && !clienteId.isBlank()
                ? clienteId
                : agendamento == null ? null : agendamento.clienteId();
        ClienteResumo cliente = clienteResolvido == null
                ? null
                : clienteConsulta.buscar(clienteResolvido)
                        .orElseThrow(() -> new RecursoNaoEncontradoException("Cliente", clienteResolvido));

        String pacoteResolvido = pacoteId != null && !pacoteId.isBlank()
                ? pacoteId
                : agendamento == null ? null : agendamento.pacoteId();
        if (pacoteResolvido == null) {
            throw new RegraDeNegocioException("PACOTE_OBRIGATORIO",
                    "O contrato precisa de um pacote vinculado.");
        }
        PacoteResumo pacote = pacoteConsulta.buscar(pacoteResolvido)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Pacote", pacoteResolvido));

        EstudioConfig estudio = estudioService.obter();
        boolean mesmoPacoteDoAgendamento = agendamento != null
                && pacoteResolvido.equals(agendamento.pacoteId());
        return new ContratoSnapshot(
                montarCliente(cliente, agendamento),
                montarPacote(pacote, mesmoPacoteDoAgendamento ? agendamento : null, agora),
                montarAgendamento(agendamento, valorAcordado),
                montarEstudio(estudio),
                montarDeslocamento(agendamento),
                modeloVersao);
    }

    private static ContratoSnapshot.ClienteSnapshot montarCliente(ClienteResumo cliente,
                                                                  ResumoAgendamento agendamento) {
        if (cliente != null) {
            return new ContratoSnapshot.ClienteSnapshot(
                    cliente.nome(), cliente.whatsapp(), cliente.email(),
                    cliente.documento(), cliente.tipoDocumento(), cliente.cidade());
        }
        if (agendamento != null && agendamento.contato() != null) {
            return new ContratoSnapshot.ClienteSnapshot(
                    agendamento.contato().nome(), agendamento.contato().whatsapp(),
                    null, null, null, null);
        }
        // Reserva criada antes do cadastro: os dados sao completados no aceite.
        return new ContratoSnapshot.ClienteSnapshot(
                ContratoSnapshot.CLIENTE_A_PREENCHER, null, null, null, null, null);
    }

    private static ContratoSnapshot.PacoteSnapshot montarPacote(PacoteResumo pacote,
                                                                 ResumoAgendamento agendamento,
                                                                 Instant agora) {
        int fotos = pacote.quantidadeFotosInclusas();
        int videos = pacote.quantidadeVideosInclusos();
        var valorFotoExtra = pacote.valorFotoExtra();
        List<FaixaFotoExtraSnapshot> faixasFotoExtra = pacote.faixasFotoExtra();
        ContratoSnapshot.PromocaoSnapshot promocao = pacote.promocaoAplicada(agora)
                .map(p -> new ContratoSnapshot.PromocaoSnapshot(p.valorPromocional(), p.rotulo()))
                .orElse(null);

        if (agendamento != null && agendamento.condicoes() != null) {
            fotos = agendamento.condicoes().quantidadeFotosInclusas();
            videos = agendamento.condicoes().quantidadeVideosInclusos();
            valorFotoExtra = agendamento.condicoes().valorFotoExtra();
            faixasFotoExtra = agendamento.condicoes().faixasFotoExtra();
            promocao = agendamento.condicoes().promocaoValor() == null ? null
                    : new ContratoSnapshot.PromocaoSnapshot(
                            agendamento.condicoes().promocaoValor(),
                            agendamento.condicoes().promocaoRotulo());
        }

        var valorEfetivo = valorPacote(pacote, agendamento, promocao, agora);

        return new ContratoSnapshot.PacoteSnapshot(
                pacote.nome(),
                pacote.duracaoMinutos(),
                pacote.valor(),
                pacote.itensInclusos() == null ? List.of() : pacote.itensInclusos(),
                fotos,
                videos,
                valorFotoExtra,
                faixasFotoExtra,
                promocao,
                valorEfetivo);
    }

    /**
     * O valor efetivo do pacote exclui a taxa de deslocamento. Em agendas com
     * condicoes congeladas, usa a promocao congelada ou o valor de tabela; sem
     * condicoes, usa o valor vigente do catalogo na emissao.
     */
    private static java.math.BigDecimal valorPacote(PacoteResumo pacote,
                                                    ResumoAgendamento agendamento,
                                                    ContratoSnapshot.PromocaoSnapshot promocao,
                                                    Instant agora) {
        if (promocao != null) {
            return promocao.valorPromocional();
        }
        if (agendamento != null && agendamento.condicoes() != null) {
            var valorTabela = agendamento.condicoes().valorTabela();
            if (valorTabela != null) {
                return valorTabela;
            }
        }
        return pacote.valorEfetivo(agora);
    }

    private static ContratoSnapshot.DeslocamentoSnapshot montarDeslocamento(
            ResumoAgendamento agendamento) {
        if (agendamento == null || agendamento.taxaDeslocamento() == null) {
            return null;
        }
        var valor = agendamento.taxaDeslocamento();
        if (valor.signum() <= 0) {
            return null;
        }
        boolean repassado = agendamento.taxaDeslocamentoRepassada();
        var cobrado = repassado ? valor : java.math.BigDecimal.ZERO;
        var absorvido = repassado ? java.math.BigDecimal.ZERO : valor;
        return new ContratoSnapshot.DeslocamentoSnapshot(valor, repassado, cobrado, absorvido);
    }

    private static ContratoSnapshot.AgendamentoSnapshot montarAgendamento(
            ResumoAgendamento agendamento, java.math.BigDecimal valorAcordado) {
        if (agendamento == null) {
            return null;
        }
        return new ContratoSnapshot.AgendamentoSnapshot(
                agendamento.dataHoraInicio(),
                agendamento.dataHoraFim(),
                agendamento.local(),
                valorAcordado == null ? agendamento.valorAcordado() : valorAcordado);
    }

    private static ContratoSnapshot.EstudioSnapshot montarEstudio(EstudioConfig estudio) {
        return new ContratoSnapshot.EstudioSnapshot(
                estudio.getNome(),
                estudio.getRazaoSocial(),
                estudio.getCnpj(),
                estudio.getEndereco(),
                estudio.getCidade(),
                estudio.getEstado(),
                estudio.getEmail(),
                estudio.getTelefone(),
                estudio.getResponsavel(),
                estudio.getSite(),
                estudio.getForo(),
                estudio.getPercentualEntradaPadrao(),
                estudio.getChavePix(),
                estudio.getInstrucoesPagamento(),
                estudio.getPrazoPagamentoDias());
    }
}
