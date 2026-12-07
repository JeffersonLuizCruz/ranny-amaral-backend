package com.ranny.fotografia.contrato.service;

import com.ranny.fotografia.agenda.AgendaComando;
import com.ranny.fotografia.agenda.AgendamentoConsulta;
import com.ranny.fotografia.arquivo.ArquivoFinalidade;
import com.ranny.fotografia.arquivo.ArquivoUpload;
import com.ranny.fotografia.contrato.ContratoConsulta;
import com.ranny.fotografia.contrato.api.ContratoRequest;
import com.ranny.fotografia.contrato.api.ContratoResponse;
import com.ranny.fotografia.contrato.api.ComprovanteDownloadResponse;
import com.ranny.fotografia.contrato.api.LinkAceiteRequest;
import com.ranny.fotografia.contrato.api.PagamentoContratoRequests;
import com.ranny.fotografia.contrato.api.RemarcacaoContratoRequest;
import com.ranny.fotografia.contrato.api.SolicitacaoAceiteResponse;
import com.ranny.fotografia.contrato.api.SubstituicaoContratoRequest;
import com.ranny.fotografia.contrato.model.Contrato;
import com.ranny.fotografia.contrato.model.DadosContrato;
import com.ranny.fotografia.contrato.model.ModeloContrato;
import com.ranny.fotografia.contrato.model.SituacaoContrato;
import com.ranny.fotografia.contrato.model.SolicitacaoAceite;
import com.ranny.fotografia.contrato.model.documento.ContratoClausula;
import com.ranny.fotografia.contrato.model.documento.ContratoSnapshot;
import com.ranny.fotografia.contrato.model.documento.StatusAceite;
import com.ranny.fotografia.contrato.model.documento.StatusSolicitacaoAceite;
import com.ranny.fotografia.contrato.repository.ContratoRepository;
import com.ranny.fotografia.contrato.repository.ContratoSpecifications;
import com.ranny.fotografia.contrato.repository.SolicitacaoAceiteRepository;
import com.ranny.fotografia.pacote.PacoteConsulta;
import com.ranny.fotografia.shared.api.PaginaResponse;
import com.ranny.fotografia.shared.api.Paginacao;
import com.ranny.fotografia.shared.events.ContratoDesvinculadoEvent;
import com.ranny.fotografia.shared.events.ContratoExcluidoEvent;
import com.ranny.fotografia.shared.exception.RecursoNaoEncontradoException;
import com.ranny.fotografia.shared.exception.RegraDeNegocioException;
import com.ranny.fotografia.shared.financeiro.CalculadoraPagamento;
import com.ranny.fotografia.shared.model.FormaPagamentoSaldo;
import com.ranny.fotografia.shared.model.PagamentoStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * PATTERN: Facade + State Machine (delegada ao agregado) + Observer (eventos).
 *
 * <p>O service orquestra os casos de uso do contrato: cria o snapshot, resolve
 * clausulas, numera, aplica transicoes e publica eventos. Nenhuma regra de
 * transicao vive aqui: o agregado {@link Contrato} valida seu proprio estado.
 *
 * <p>O metodo de criacao e {@code synchronized} para serializar a numeracao
 * dentro de uma instancia (o UNIQUE no banco e a segunda barreira). Em cluster,
 * a evolucao prevista e usar uma sequence/contador transacional.
 */
@Service
public class ContratoService implements ContratoConsulta {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter DATA_HORA =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.forLanguageTag("pt-BR"));
    private static final String FORMA_PAGAMENTO_PADRAO = "Pix";
    private static final String CONDICOES_PAGAMENTO_PADRAO =
            "Entrada na reserva; saldo no dia do ensaio, via Pix ou dinheiro, registrado pelo estudio.";

    private final ContratoRepository contratoRepository;
    private final SolicitacaoAceiteRepository solicitacaoRepository;
    private final ModeloContratoService modeloService;
    private final EstudioService estudioService;
    private final SnapshotFactory snapshotFactory;
    private final ResolvedorClausulas resolvedorClausulas;
    private final ContratoNumerador numerador;
    private final PacoteConsulta pacoteConsulta;
    private final AgendamentoConsulta agendamentoConsulta;
    private final AgendaComando agendaComando;
    private final ApplicationEventPublisher eventos;
    private final ArquivoUpload arquivoUpload;

    public ContratoService(ContratoRepository contratoRepository,
                           SolicitacaoAceiteRepository solicitacaoRepository,
                           ModeloContratoService modeloService,
                           EstudioService estudioService,
                           SnapshotFactory snapshotFactory,
                           ResolvedorClausulas resolvedorClausulas,
                           ContratoNumerador numerador,
                           PacoteConsulta pacoteConsulta,
                           AgendamentoConsulta agendamentoConsulta,
                           AgendaComando agendaComando,
                           ApplicationEventPublisher eventos,
                           ArquivoUpload arquivoUpload) {
        this.contratoRepository = contratoRepository;
        this.solicitacaoRepository = solicitacaoRepository;
        this.modeloService = modeloService;
        this.estudioService = estudioService;
        this.snapshotFactory = snapshotFactory;
        this.resolvedorClausulas = resolvedorClausulas;
        this.numerador = numerador;
        this.pacoteConsulta = pacoteConsulta;
        this.agendamentoConsulta = agendamentoConsulta;
        this.agendaComando = agendaComando;
        this.eventos = eventos;
        this.arquivoUpload = arquivoUpload;
    }

    @Transactional(readOnly = true)
    public PaginaResponse<ContratoResponse> listar(StatusAceite status, PagamentoStatus statusEntrada,
                                                   PagamentoStatus statusSaldoFinal,
                                                   SituacaoContrato situacao,
                                                   String clienteId, String agendamentoId, String busca,
                                                   Integer pagina, Integer tamanho) {
        Specification<Contrato> spec = (root, query, cb) -> cb.conjunction();
        Specification<Contrato> filtroStatus = ContratoSpecifications.comStatus(status);
        if (filtroStatus != null) {
            spec = spec.and(filtroStatus);
        }
        Specification<Contrato> filtroEntrada = ContratoSpecifications.comStatusEntrada(statusEntrada);
        if (filtroEntrada != null) {
            spec = spec.and(filtroEntrada);
        }
        Specification<Contrato> filtroSaldoFinal =
                ContratoSpecifications.comStatusSaldoFinal(statusSaldoFinal);
        if (filtroSaldoFinal != null) {
            spec = spec.and(filtroSaldoFinal);
        }
        Specification<Contrato> filtroSituacao = ContratoSpecifications.daSituacao(situacao);
        if (filtroSituacao != null) {
            spec = spec.and(filtroSituacao);
        }
        Specification<Contrato> filtroCliente = ContratoSpecifications.doCliente(clienteId);
        if (filtroCliente != null) {
            spec = spec.and(filtroCliente);
        }
        Specification<Contrato> filtroAgendamento = ContratoSpecifications.doAgendamento(agendamentoId);
        if (filtroAgendamento != null) {
            spec = spec.and(filtroAgendamento);
        }
        Specification<Contrato> filtroBusca = ContratoSpecifications.busca(busca);
        if (filtroBusca != null) {
            spec = spec.and(filtroBusca);
        }
        // Na fila de aprovacao o comprovante mais antigo deve aparecer primeiro.
        Sort ordenacao = situacao == SituacaoContrato.COMPROVANTE_EM_ANALISE
                ? Sort.by(Sort.Direction.ASC, "auditoria.atualizadoEm")
                : Sort.by(Sort.Direction.DESC, "dataEmissao");
        var pageable = Paginacao.de(pagina, tamanho, ordenacao);
        return PaginaResponse.de(contratoRepository.findAll(spec, pageable), ContratoResponse::de);
    }

    @Transactional(readOnly = true)
    public ContratoResponse buscarPorId(String id) {
        return ContratoResponse.de(obter(id));
    }

    @Transactional
    public synchronized ContratoResponse criar(ContratoRequest request) {
        String numero = numerador.proximoNumero(anoAtual());
        DadosContrato dados = montarDados(request, numero, null);
        Contrato contrato = Contrato.criar(dados);
        contratoRepository.save(contrato);
        publicar(contrato);
        return ContratoResponse.de(contrato);
    }

    @Transactional
    public ContratoResponse atualizar(String id, ContratoRequest request) {
        Contrato contrato = obter(id);
        contrato.validarAtualizacaoProposta();
        DadosContrato dados = montarDados(request, contrato.getNumero(), contrato.getDataEmissao());
        contrato.atualizar(dados);
        // Se a proposta estava pendente/expirada, o agregado voltou para rascunho
        // e o link anterior nao pode mais ser aceito.
        cancelarLinksAbertos(contrato.getId());
        publicar(contrato);
        return ContratoResponse.de(contrato);
    }

    @Transactional
    public ContratoResponse duplicar(String id) {
        Contrato original = obter(id);
        if (original.getStatusAceite() == StatusAceite.SUBSTITUIDO) {
            throw new RegraDeNegocioException("CONTRATO_SUBSTITUIDO",
                    "Contrato substituido nao pode ser duplicado; use o contrato atual.");
        }
        Contrato duplicado = original.duplicar(numerador.proximoNumero(anoAtual()));
        contratoRepository.save(duplicado);
        publicar(duplicado);
        return ContratoResponse.de(duplicado);
    }

    @Transactional
    public void excluir(String id) {
        Contrato contrato = obter(id);
        contrato.validarExclusao();
        String agendamentoId = contrato.getAgendamentoId();
        contratoRepository.delete(contrato);
        eventos.publishEvent(new ContratoExcluidoEvent(contrato.getId(), agendamentoId));
    }

    // ------------------------------------------------------------------
    // Aceite
    // ------------------------------------------------------------------

    @Transactional
    public SolicitacaoAceiteResponse gerarLink(String contratoId, LinkAceiteRequest request) {
        Contrato contrato = obter(contratoId);
        int dias = request == null || request.expiresInDays() == null
                ? SolicitacaoAceite.VALIDADE_PADRAO_DIAS
                : request.expiresInDays();

        cancelarLinksAbertos(contrato.getId());

        SolicitacaoAceite solicitacao = SolicitacaoAceite.criar(contrato.getId(), dias);
        solicitacaoRepository.save(solicitacao);
        contrato.registrarLink(solicitacao);
        publicar(contrato);
        return SolicitacaoAceiteResponse.de(solicitacao);
    }

    @Transactional(readOnly = true)
    public List<SolicitacaoAceiteResponse> listarLinks(String contratoId) {
        obter(contratoId);
        return solicitacaoRepository.findByContratoIdOrderByCriadaEmDesc(contratoId)
                .stream()
                .map(SolicitacaoAceiteResponse::de)
                .toList();
    }

    @Transactional
    public void cancelarLink(String contratoId, String linkId) {
        SolicitacaoAceite solicitacao = solicitacaoRepository.findById(linkId)
                .filter(item -> item.getContratoId().equals(contratoId))
                .orElseThrow(() -> new RecursoNaoEncontradoException("Link de aceite", linkId));
        solicitacao.cancelar();

        Contrato contrato = obter(contratoId);
        if (linkId.equals(contrato.getSolicitacaoAtualId())) {
            contrato.cancelarLink();
            publicar(contrato);
        }
    }

    @Transactional
    public ContratoResponse reabrir(String id) {
        Contrato contrato = obter(id);
        contrato.reabrir();
        cancelarLinksAbertos(contrato.getId());
        publicar(contrato);
        return ContratoResponse.de(contrato);
    }

    @Transactional
    public ContratoResponse cancelar(String id) {
        Contrato contrato = obter(id);
        contrato.cancelar();
        cancelarLinksAbertos(contrato.getId());
        publicar(contrato);
        return ContratoResponse.de(contrato);
    }

    /**
     * Cancela o envio de um contrato ainda nao assinado e desvincula o
     * agendamento, liberando-o para correcao.
     *
     * <p>Nao publica o evento de status comercial para nao cancelar o ensaio.
     * A agenda recebe apenas o evento de desvinculo.
     */
    @Transactional
    public ContratoResponse cancelarEnvio(String id, String motivo, String por) {
        Contrato contrato = obter(id);
        if (contrato.getStatusAceite() == StatusAceite.ACEITO) {
            throw new RegraDeNegocioException("CONTRATO_ACEITO",
                    "Contrato ja aceito nao pode ter o envio cancelado. Use a substituicao de contrato.");
        }
        String agendamentoId = contrato.getAgendamentoId();
        cancelarLinksAbertos(contrato.getId());
        contrato.cancelarEnvio(motivo, por, Instant.now());
        if (agendamentoId != null && !agendamentoId.isBlank()) {
            eventos.publishEvent(new ContratoDesvinculadoEvent(contrato.getId(), agendamentoId));
        }
        return ContratoResponse.de(contrato);
    }

    /**
     * Substitui um contrato aceito por outro, no mesmo agendamento.
     *
     * <p>O contrato antigo vira {@code SUBSTITUIDO} e permanece no historico.
     * O valor ja pago no contrato antigo e transferido para o novo como entrada;
     * o saldo restante e recalculado sobre o novo total.
     */
    @Transactional
    public ContratoResponse substituir(String id, SubstituicaoContratoRequest request, String por) {
        Contrato antigo = obter(id);
        if (antigo.getStatusAceite() != StatusAceite.ACEITO) {
            throw new RegraDeNegocioException("CONTRATO_NAO_SUBSTITUIVEL",
                    "Somente contratos aceitos podem ser substituidos.");
        }

        ContratoRequest novo = request.novoContrato();
        if (novo == null || novo.pacoteId() == null || novo.pacoteId().isBlank()) {
            throw new RegraDeNegocioException("PACOTE_OBRIGATORIO",
                    "Informe o pacote do novo contrato.");
        }

        String agendamentoId = antigo.getAgendamentoId();
        if (agendamentoId == null || agendamentoId.isBlank()) {
            throw new RegraDeNegocioException("AGENDAMENTO_OBRIGATORIO",
                    "O contrato precisa estar vinculado a um agendamento para ser substituido.");
        }

        var agendamento = agendamentoConsulta.buscar(agendamentoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Agendamento", agendamentoId));
        if (agendamento.realizado() || agendamento.cancelado()) {
            throw new RegraDeNegocioException("AGENDAMENTO_NAO_SUBSTITUIVEL",
                    "O agendamento nao esta em um estado que permita substituicao de contrato.");
        }

        Instant agora = Instant.now();
        BigDecimal total = novo.valorTotal() != null
                ? CalculadoraPagamento.normalizar(novo.valorTotal())
                : pacoteConsulta.buscar(novo.pacoteId())
                        .map(pacote -> pacote.valorEfetivo(agora))
                        .orElseThrow(() -> new RegraDeNegocioException("VALOR_TOTAL_OBRIGATORIO",
                                "Informe o valor total do novo contrato."));

        OffsetDateTime inicio = request.dataHoraInicio() != null
                ? request.dataHoraInicio() : agendamento.dataHoraInicio();
        OffsetDateTime fim = request.dataHoraFim() != null
                ? request.dataHoraFim() : agendamento.dataHoraFim();
        String local = request.local() != null && !request.local().isBlank()
                ? request.local().trim() : agendamento.local();

        ContratoSnapshot snapshotBase = novo.snapshot();
        if (snapshotBase == null) {
            String clienteId = antigo.getClienteId() != null ? antigo.getClienteId() : novo.clienteId();
            snapshotBase = snapshotFactory.montar(
                    null, clienteId, agendamentoId, novo.pacoteId(),
                    modeloService.obter(novo.modeloId()).getVersao(), total);
        }
        ContratoSnapshot snapshotAjustado = snapshotBase.comAgendamento(
                new ContratoSnapshot.AgendamentoSnapshot(inicio, fim, local, total));

        BigDecimal valorPago = valorPago(antigo);
        BigDecimal entrada;
        if (valorPago.signum() > 0) {
            entrada = valorPago.min(total);
        } else if (novo.valorEntrada() != null) {
            entrada = CalculadoraPagamento.normalizar(novo.valorEntrada()).min(total);
        } else {
            BigDecimal percentual = novo.percentualEntrada() != null
                    ? CalculadoraPagamento.normalizar(novo.percentualEntrada())
                    : estudioService.obter().getPercentualEntradaPadrao();
            entrada = CalculadoraPagamento.valorEntrada(total, percentual);
        }
        BigDecimal percentual = CalculadoraPagamento.percentualEntrada(total, entrada);

        ContratoRequest ajustado = new ContratoRequest(
                antigo.getClienteId() != null ? antigo.getClienteId() : novo.clienteId(),
                agendamentoId,
                novo.pacoteId(),
                novo.modeloId(),
                novo.titulo(),
                novo.clausulas(),
                snapshotAjustado,
                total,
                entrada,
                percentual,
                novo.formaPagamento(),
                novo.condicoesPagamento(),
                novo.dataValidade(),
                novo.observacoes());

        Contrato novoContrato = Contrato.criar(
                montarDados(ajustado, numerador.proximoNumero(anoAtual()), null));
        novoContrato.transferirCredito(valorPago, antigo.getNumero(), agora, por);
        contratoRepository.save(novoContrato);

        antigo.substituir(novoContrato.getId(), novoContrato.getNumero(),
                request.motivo(), por, agora);
        antigo.desvincularAgendamento();
        cancelarLinksAbertos(antigo.getId());

        agendaComando.aplicarSubstituicao(new AgendaComando.SubstituicaoContrato(
                agendamentoId,
                antigo.getId(),
                novoContrato.getId(),
                novoContrato.getPacoteId(),
                novoContrato.getValorTotal(),
                novoContrato.getValorEntrada(),
                novoContrato.getPercentualEntrada(),
                inicio,
                fim,
                local,
                novoContrato.getPagamento().copiar(),
                novoContrato.getPagamentoFinal().copiar(),
                condicoesDoSnapshot(novoContrato)));

        return ContratoResponse.de(novoContrato);
    }

    /**
     * Remarca um contrato aceito sem criar novo contrato nem exigir novo aceite.
     *
     * <p>Atualiza o agendamento e o snapshot do mesmo contrato. Pacote, valores,
     * pagamentos e status de aceite permanecem intactos. O motivo e opcional e
     * fica registrado no historico.
     */
    @Transactional
    public ContratoResponse remarcar(String id, RemarcacaoContratoRequest request, String por) {
        Contrato contrato = obter(id);
        if (contrato.getStatusAceite() != StatusAceite.ACEITO) {
            throw new RegraDeNegocioException("CONTRATO_NAO_REMARCAREL",
                    "Somente contratos aceitos podem ser remarcados.");
        }

        String agendamentoId = contrato.getAgendamentoId();
        if (agendamentoId == null || agendamentoId.isBlank()) {
            throw new RegraDeNegocioException("AGENDAMENTO_OBRIGATORIO",
                    "O contrato precisa estar vinculado a um agendamento para ser remarcado.");
        }

        var agendamento = agendamentoConsulta.buscar(agendamentoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Agendamento", agendamentoId));
        if (agendamento.realizado() || agendamento.cancelado()) {
            throw new RegraDeNegocioException("AGENDAMENTO_NAO_REMARCAREL",
                    "O agendamento nao esta em um estado que permita remarcacao.");
        }

        OffsetDateTime inicio = request.dataHoraInicio();
        OffsetDateTime fim = request.dataHoraFim();
        String local = request.local() == null ? "" : request.local().trim();
        if (inicio == null || fim == null || !fim.isAfter(inicio)) {
            throw new RegraDeNegocioException("PERIODO_INVALIDO",
                    "O fim do ensaio deve ser depois do inicio.");
        }
        if (local.isBlank()) {
            throw new RegraDeNegocioException("LOCAL_OBRIGATORIO",
                    "Informe o local do ensaio.");
        }

        boolean mesmaAgenda =
                inicio.toInstant().equals(agendamento.dataHoraInicio().toInstant())
                        && fim.toInstant().equals(agendamento.dataHoraFim().toInstant())
                        && local.equals(agendamento.local());
        if (mesmaAgenda) {
            return ContratoResponse.de(contrato);
        }

        ContratoSnapshot atual = contrato.getSnapshot();
        if (atual == null) {
            throw new RegraDeNegocioException("SNAPSHOT_AUSENTE",
                    "O contrato nao possui snapshot para atualizar.");
        }
        BigDecimal valorAcordado = atual.agendamento() != null
                && atual.agendamento().valorAcordado() != null
                ? atual.agendamento().valorAcordado()
                : agendamento.valorAcordado();
        ContratoSnapshot novoSnapshot = atual.comAgendamento(
                new ContratoSnapshot.AgendamentoSnapshot(inicio, fim, local, valorAcordado));
        List<ContratoClausula> novasClausulas = reResolverClausulas(contrato, novoSnapshot);

        Instant agora = Instant.now();
        agendaComando.aplicarRemarcacao(new AgendaComando.Remarcacao(
                agendamentoId, contrato.getId(), inicio, fim, local));
        contrato.remarcarAgendamento(
                novoSnapshot,
                novasClausulas,
                detalheRemarcacao(agendamento, inicio, fim, local, request.motivo(), por),
                agora);

        return ContratoResponse.de(contrato);
    }

    private List<ContratoClausula> reResolverClausulas(Contrato contrato, ContratoSnapshot snapshot) {
        List<ContratoClausula> modelo = contrato.getClausulasModelo();
        if (modelo == null || modelo.isEmpty()) {
            return contrato.getClausulas();
        }
        ResolvedorClausulas.DadosResolucao dados = new ResolvedorClausulas.DadosResolucao(
                contrato.getNumero(),
                contrato.getDataEmissao(),
                contrato.getDataValidade(),
                contrato.getValorTotal(),
                contrato.getValorEntrada(),
                contrato.getPercentualEntrada(),
                contrato.getSaldoRestante(),
                contrato.getFormaPagamento());
        return resolvedorClausulas.resolver(modelo, snapshot, dados);
    }

    private static String detalheRemarcacao(
            com.ranny.fotografia.agenda.AgendamentoConsulta.ResumoAgendamento agendamento,
            OffsetDateTime inicio, OffsetDateTime fim, String local,
            String motivo, String por) {
        String anterior = formatar(agendamento.dataHoraInicio()) + " em " + agendamento.local();
        String nova = formatar(inicio) + " a " + formatar(fim) + " em " + local;
        StringBuilder detalhe = new StringBuilder(
                "Atendimento remarcado de %s para %s.".formatted(anterior, nova));
        if (motivo != null && !motivo.isBlank()) {
            detalhe.append(" Motivo: ").append(motivo.trim());
            if (!detalhe.toString().endsWith(".")) {
                detalhe.append('.');
            }
        }
        if (por != null && !por.isBlank()) {
            detalhe.append(" Registrado por ").append(por.trim()).append('.');
        }
        return detalhe.toString();
    }

    private static String formatar(OffsetDateTime data) {
        return data == null ? "" : DATA_HORA.format(data.atZoneSameInstant(FUSO));
    }

    // ------------------------------------------------------------------
    // Pagamentos
    // ------------------------------------------------------------------

    @Transactional
    public ContratoResponse confirmarPagamento(String id, PagamentoContratoRequests.ConfirmacaoRequest request) {
        Contrato contrato = obter(id);
        String por = request == null || request.confirmadoPor() == null || request.confirmadoPor().isBlank()
                ? "Equipe do estudio"
                : request.confirmadoPor();
        contrato.confirmarPagamento(Instant.now(), por);
        publicar(contrato);
        return ContratoResponse.de(contrato);
    }

    @Transactional
    public ContratoResponse rejeitarComprovante(String id, PagamentoContratoRequests.RejeicaoRequest request) {
        Contrato contrato = obter(id);
        contrato.rejeitarComprovante(request.motivo(), Instant.now());
        publicar(contrato);
        return ContratoResponse.de(contrato);
    }

    @Transactional
    public ContratoResponse isentarEntrada(String id) {
        Contrato contrato = obter(id);
        contrato.isentarEntrada();
        publicar(contrato);
        return ContratoResponse.de(contrato);
    }

    @Transactional
    public ContratoResponse registrarPagamentoFinal(String id,
                                                    PagamentoContratoRequests.PagamentoFinalRequest request) {
        Contrato contrato = obter(id);
        validarSaldoFinal(contrato);
        BigDecimal valor = request.valor() == null ? contrato.getSaldoRestante() : request.valor();
        contrato.registrarPagamentoFinal(
                valor,
                request.formaPagamento() == null ? FormaPagamentoSaldo.OUTRO : request.formaPagamento(),
                request.recebidoEm() == null ? Instant.now() : request.recebidoEm(),
                request.recebidoPor() == null ? "Equipe do estudio" : request.recebidoPor(),
                request.observacoes());
        publicar(contrato);
        return ContratoResponse.de(contrato);
    }

    @Transactional
    public ContratoResponse isentarPagamentoFinal(String id) {
        Contrato contrato = obter(id);
        validarSaldoFinal(contrato);
        contrato.isentarPagamentoFinal();
        publicar(contrato);
        return ContratoResponse.de(contrato);
    }

    @Transactional
    public ContratoResponse reabrirPagamentoFinal(String id) {
        Contrato contrato = obter(id);
        contrato.reabrirPagamentoFinal();
        publicar(contrato);
        return ContratoResponse.de(contrato);
    }

    @Transactional(readOnly = true)
    public ComprovanteDownloadResponse urlComprovante(String id) {
        Contrato contrato = obter(id);
        String arquivoId = contrato.getPagamento() == null
                ? null
                : contrato.getPagamento().getArquivoId();
        if (arquivoId == null || arquivoId.isBlank()) {
            throw new RecursoNaoEncontradoException("Comprovante", id);
        }
        ArquivoUpload.UrlDownload download = arquivoUpload.urlDownload(
                arquivoId, ArquivoFinalidade.COMPROVANTE_PAGAMENTO, contrato.getId());
        return new ComprovanteDownloadResponse(download.url(), download.expiraEm());
    }

    // ------------------------------------------------------------------
    // Montagem
    // ------------------------------------------------------------------

    private DadosContrato montarDados(ContratoRequest request, String numero, Instant dataEmissao) {
        ModeloContrato modelo = modeloService.obter(request.modeloId());
        Instant agora = Instant.now();

        String clienteId = request.clienteId() != null && !request.clienteId().isBlank()
                ? request.clienteId()
                : agendamentoConsulta.buscar(request.agendamentoId())
                        .map(agendamento -> agendamento.clienteId())
                        .orElse(null);

        String pacoteId = request.pacoteId() != null && !request.pacoteId().isBlank()
                ? request.pacoteId()
                : agendamentoConsulta.buscar(request.agendamentoId())
                        .map(agendamento -> agendamento.pacoteId())
                        .orElse(null);

        BigDecimal valorTotal = request.valorTotal() != null
                ? CalculadoraPagamento.normalizar(request.valorTotal())
                : resolverValorTotal(request.agendamentoId(), pacoteId, agora);

        ContratoSnapshot snapshot = snapshotFactory.montar(
                request.snapshot(), clienteId, request.agendamentoId(), pacoteId,
                modelo.getVersao(), valorTotal);
        if (snapshot.deslocamento() != null && snapshot.deslocamento().repassado()
                && snapshot.deslocamento().valor() != null
                && valorTotal.compareTo(snapshot.deslocamento().valor()) < 0) {
            throw new RegraDeNegocioException("DESLOCAMENTO_MAIOR_QUE_TOTAL",
                    "O valor total nao pode ser menor que a taxa de deslocamento repassada.");
        }

        BigDecimal percentual;
        BigDecimal entrada;
        if (request.valorEntrada() != null) {
            entrada = CalculadoraPagamento.normalizar(request.valorEntrada());
            percentual = request.percentualEntrada() != null
                    ? CalculadoraPagamento.normalizar(request.percentualEntrada())
                    : CalculadoraPagamento.percentualEntrada(valorTotal, entrada);
        } else {
            percentual = request.percentualEntrada() != null
                    ? CalculadoraPagamento.normalizar(request.percentualEntrada())
                    : estudioService.obter().getPercentualEntradaPadrao();
            entrada = CalculadoraPagamento.valorEntrada(valorTotal, percentual);
        }

        List<ContratoClausula> clausulasModelo = modelo.getClausulas();
        List<ContratoClausula> fonte = request.clausulas() == null || request.clausulas().isEmpty()
                ? clausulasModelo
                : request.clausulas();

        ResolvedorClausulas.DadosResolucao dadosResolucao = new ResolvedorClausulas.DadosResolucao(
                numero,
                dataEmissao == null ? agora : dataEmissao,
                request.dataValidade(),
                valorTotal,
                entrada,
                percentual,
                CalculadoraPagamento.saldoRestante(valorTotal, entrada),
                request.formaPagamento() == null ? FORMA_PAGAMENTO_PADRAO : request.formaPagamento());
        List<ContratoClausula> clausulas = resolvedorClausulas.resolver(fonte, snapshot, dadosResolucao);

        return new DadosContrato(
                null,
                numero,
                clienteId,
                request.agendamentoId(),
                pacoteId,
                modelo.getId(),
                request.titulo() == null || request.titulo().isBlank() ? modelo.getNome() : request.titulo(),
                clausulas,
                clausulasModelo,
                snapshot,
                valorTotal,
                entrada,
                percentual,
                request.formaPagamento() == null ? FORMA_PAGAMENTO_PADRAO : request.formaPagamento(),
                request.condicoesPagamento() == null ? CONDICOES_PAGAMENTO_PADRAO : request.condicoesPagamento(),
                dataEmissao == null ? agora : dataEmissao,
                request.dataValidade(),
                request.observacoes());
    }

    private BigDecimal resolverValorTotal(String agendamentoId, String pacoteId, Instant agora) {
        return agendamentoConsulta.buscar(agendamentoId)
                .map(agendamento -> agendamento.valorAcordado())
                .or(() -> pacoteConsulta.buscar(pacoteId).map(pacote -> pacote.valorEfetivo(agora)))
                .orElseThrow(() -> new RegraDeNegocioException("VALOR_TOTAL_OBRIGATORIO",
                        "Informe o valor total ou vincule um agendamento/pacote."));
    }

    private void cancelarLinksAbertos(String contratoId) {
        solicitacaoRepository.findByContratoIdAndStatusIn(contratoId,
                        List.of(StatusSolicitacaoAceite.PENDENTE, StatusSolicitacaoAceite.VISUALIZADA))
                .forEach(SolicitacaoAceite::cancelar);
    }

    private void publicar(Contrato contrato) {
        eventos.publishEvent(ContratoEventoFactory.de(contrato));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ResumoFinanceiro> buscarPorAgendamento(String agendamentoId) {
        if (agendamentoId == null || agendamentoId.isBlank()) {
            return Optional.empty();
        }
        return contratoRepository.findFirstByAgendamentoIdOrderByDataEmissaoDesc(agendamentoId)
                .map(ContratoService::paraResumoFinanceiro);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, ResumoFinanceiro> buscarPorAgendamentos(Collection<String> agendamentoIds) {
        if (agendamentoIds == null || agendamentoIds.isEmpty()) {
            return Map.of();
        }
        Map<String, ResumoFinanceiro> resumos = new LinkedHashMap<>();
        contratoRepository.findByAgendamentoIdInOrderByDataEmissaoDesc(agendamentoIds)
                .forEach(contrato -> {
                    if (contrato.getAgendamentoId() != null) {
                        resumos.putIfAbsent(contrato.getAgendamentoId(),
                                paraResumoFinanceiro(contrato));
                    }
                });
        return resumos;
    }

    @Override
    @Transactional(readOnly = true)
    public ResumoPendentes resumoPendentes() {
        return new ResumoPendentes(
                contratoRepository.countByStatusAceite(StatusAceite.PENDENTE),
                contratoRepository.countByStatusAceiteNotAndStatusPagamento(
                        StatusAceite.CANCELADO, PagamentoStatus.PENDENTE),
                contratoRepository.countByStatusAceiteNotAndStatusPagamentoFinal(
                        StatusAceite.CANCELADO, PagamentoStatus.PENDENTE));
    }

    private static ResumoFinanceiro paraResumoFinanceiro(Contrato contrato) {
        return new ResumoFinanceiro(
                contrato.getId(),
                contrato.getAgendamentoId(),
                contrato.getValorTotal(),
                contrato.getValorEntrada(),
                contrato.getPercentualEntrada(),
                contrato.getSaldoRestante(),
                contrato.getStatusPagamento(),
                contrato.getStatusPagamentoFinal());
    }

    private static BigDecimal valorPago(Contrato contrato) {
        BigDecimal total = BigDecimal.ZERO;
        if (contrato.getPagamento() != null
                && contrato.getPagamento().getStatus() == PagamentoStatus.CONFIRMADO) {
            total = total.add(nuloParaZero(contrato.getPagamento().getValor()));
        }
        if (contrato.getPagamentoFinal() != null
                && contrato.getPagamentoFinal().getStatus() == PagamentoStatus.CONFIRMADO) {
            total = total.add(nuloParaZero(contrato.getPagamentoFinal().getValor()));
        }
        return CalculadoraPagamento.normalizar(total);
    }

    private AgendaComando.CondicoesResumo condicoesDoSnapshot(Contrato contrato) {
        var pacoteSnapshot = contrato.getSnapshot() == null ? null : contrato.getSnapshot().pacote();
        if (pacoteSnapshot == null) {
            throw new RegraDeNegocioException("CONDICOES_AUSENTES",
                    "O novo contrato nao possui o snapshot do pacote.");
        }
        var pacoteAtual = pacoteConsulta.buscar(contrato.getPacoteId())
                .orElseThrow(() -> new RecursoNaoEncontradoException(
                        "Pacote", contrato.getPacoteId()));
        var promocao = pacoteSnapshot.promocaoAplicada();
        return new AgendaComando.CondicoesResumo(
                pacoteSnapshot.quantidadeFotosInclusas(),
                pacoteAtual.quantidadeFotosProntasInclusas(),
                pacoteSnapshot.quantidadeVideosInclusos(),
                pacoteSnapshot.valorFotoExtra(),
                pacoteSnapshot.valor(),
                pacoteSnapshot.faixasFotoExtra(),
                promocao == null ? null : promocao.valorPromocional(),
                promocao == null ? null : promocao.rotulo());
    }

    private static BigDecimal nuloParaZero(BigDecimal valor) {
        return valor == null ? BigDecimal.ZERO : valor;
    }

    private void validarSaldoFinal(Contrato contrato) {
        if (contrato.getStatusAceite() == StatusAceite.CANCELADO
                || contrato.getStatusPagamento() == PagamentoStatus.CANCELADO) {
            throw new RegraDeNegocioException("ATENDIMENTO_CANCELADO",
                    "Contrato cancelado nao aceita registro de saldo final.");
        }
        if (contrato.getPagamento() == null
                || !contrato.getPagamento().getStatus().estaQuitado()) {
            throw new RegraDeNegocioException("ENTRADA_PENDENTE",
                    "Confirme a entrada antes de registrar o saldo final.");
        }
    }

    private Contrato obter(String id) {
        return contratoRepository.findById(id)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Contrato", id));
    }

    private static int anoAtual() {
        return LocalDate.now(FUSO).getYear();
    }
}
