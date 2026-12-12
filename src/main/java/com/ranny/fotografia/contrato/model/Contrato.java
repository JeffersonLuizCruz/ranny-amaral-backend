package com.ranny.fotografia.contrato.model;

import com.ranny.fotografia.contrato.model.converter.ContratoClausulasConverter;
import com.ranny.fotografia.contrato.model.converter.DadosAceiteConverter;
import com.ranny.fotografia.contrato.model.converter.HistoricoContratoConverter;
import com.ranny.fotografia.contrato.model.converter.SnapshotContratoConverter;
import com.ranny.fotografia.contrato.model.documento.ContratoClausula;
import com.ranny.fotografia.contrato.model.documento.ContratoEvento;
import com.ranny.fotografia.contrato.model.documento.ContratoEventoTipo;
import com.ranny.fotografia.contrato.model.documento.ContratoSnapshot;
import com.ranny.fotografia.contrato.model.documento.DadosAceite;
import com.ranny.fotografia.contrato.model.documento.StatusAceite;
import com.ranny.fotografia.shared.exception.RegraDeNegocioException;
import com.ranny.fotografia.shared.financeiro.CalculadoraPagamento;
import com.ranny.fotografia.shared.model.Auditoria;
import com.ranny.fotografia.shared.model.ComprovantePagamento;
import com.ranny.fotografia.shared.model.FormaPagamentoSaldo;
import com.ranny.fotografia.shared.model.PagamentoEntrada;
import com.ranny.fotografia.shared.model.PagamentoSaldo;
import com.ranny.fotografia.shared.model.PagamentoStatus;
import com.ranny.fotografia.shared.model.RejeicaoComprovante;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Agregado raiz do modulo de contratos.
 *
 * <p>PATTERN: Aggregate Root (DDD) + State Machine + Memento (snapshot).
 *
 * <p>O contrato e a fonte de verdade comercial: guarda o snapshot imutavel do
 * que foi vendido, o historico append-only e o ciclo de vida do aceite e dos
 * pagamentos. Todos os metodos publicos expressam transicoes de negocio e
 * validam o estado atual; nao existem setters.
 *
 * <p>Dados consultaveis (numero, status, valores) ficam em colunas relacionais.
 * Documentos grandes (snapshot, clausulas, historico, aceite) ficam em JSON
 * (CLOB) por meio de conversores, reduzindo joins sem perder o conteudo.
 */
@Entity
@Table(name = "contratos")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Contrato {

    @Id
    @Column(length = 64)
    private String id;

    @Version
    @Column(name = "lock_version", nullable = false)
    private long lockVersion;

    @Column(nullable = false, unique = true, length = 30)
    private String numero;

    @Column(name = "cliente_id", length = 64)
    private String clienteId;

    @Column(name = "agendamento_id", length = 64)
    private String agendamentoId;

    @Column(name = "pacote_id", length = 64)
    private String pacoteId;

    /**
     * Nomes desnormalizados do snapshot para busca e ordenacao sem varrer o
     * JSON. Sao mantidos pelo agregado em criar/atualizar/duplicar.
     */
    @Column(name = "cliente_nome", length = 120)
    private String clienteNome;

    @Column(name = "pacote_nome", length = 120)
    private String pacoteNome;

    @Column(name = "modelo_id", nullable = false, length = 64)
    private String modeloId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_aceite", nullable = false, length = 20)
    private StatusAceite statusAceite;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_pagamento", nullable = false, length = 20)
    private PagamentoStatus statusPagamento;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_pagamento_final", nullable = false, length = 20)
    private PagamentoStatus statusPagamentoFinal;

    @Column(nullable = false, length = 180)
    private String titulo;

    @Convert(converter = ContratoClausulasConverter.class)
    @Column(columnDefinition = "TEXT")
    private List<ContratoClausula> clausulas;

    @Convert(converter = ContratoClausulasConverter.class)
    @Column(name = "clausulas_modelo", columnDefinition = "TEXT")
    private List<ContratoClausula> clausulasModelo;

    @Convert(converter = SnapshotContratoConverter.class)
    @Column(nullable = false, columnDefinition = "TEXT")
    private ContratoSnapshot snapshot;

    @Column(name = "valor_total", nullable = false, precision = 10, scale = 2)
    private BigDecimal valorTotal;

    @Column(name = "valor_entrada", nullable = false, precision = 10, scale = 2)
    private BigDecimal valorEntrada;

    @Column(name = "percentual_entrada", nullable = false, precision = 5, scale = 2)
    private BigDecimal percentualEntrada;

    @Column(name = "saldo_restante", nullable = false, precision = 10, scale = 2)
    private BigDecimal saldoRestante;

    @Embedded
    private PagamentoEntrada pagamento;

    @Embedded
    private PagamentoSaldo pagamentoFinal;

    @Column(name = "forma_pagamento", length = 40)
    private String formaPagamento;

    @Column(name = "condicoes_pagamento", length = 1000)
    private String condicoesPagamento;

    @Column(name = "data_emissao", nullable = false)
    private Instant dataEmissao;

    @Column(name = "data_validade")
    private Instant dataValidade;

    @Column(name = "solicitacao_atual_id", length = 64)
    private String solicitacaoAtualId;

    @Column(name = "motivo_encerramento", length = 1000)
    private String motivoEncerramento;

    @Column(name = "encerrado_em")
    private Instant encerradoEm;

    @Column(name = "encerrado_por", length = 120)
    private String encerradoPor;

    @Column(name = "substituido_por_id", length = 64)
    private String substituidoPorId;

    @Convert(converter = DadosAceiteConverter.class)
    @Column(columnDefinition = "TEXT")
    private DadosAceite aceite;

    @Convert(converter = HistoricoContratoConverter.class)
    @Column(nullable = false, columnDefinition = "TEXT")
    private List<ContratoEvento> historico;

    @Column(length = 1000)
    private String observacoes;

    @Embedded
    private Auditoria auditoria;

    public static Contrato criar(DadosContrato dados) {
        Contrato contrato = new Contrato();
        contrato.id = dados.id() == null || dados.id().isBlank()
                ? UUID.randomUUID().toString()
                : dados.id();
        contrato.numero = dados.numero();
        contrato.auditoria = Auditoria.iniciar();
        contrato.historico = new ArrayList<>();
        contrato.aplicarDados(dados);
        contrato.statusAceite = StatusAceite.RASCUNHO;
        contrato.pagamento = PagamentoEntrada.pendente(dados.valorEntrada(), dados.percentualEntrada());
        contrato.statusPagamento = contrato.pagamento.getStatus();
        contrato.saldoRestante = CalculadoraPagamento.saldoRestante(dados.valorTotal(), dados.valorEntrada());
        contrato.pagamentoFinal = PagamentoSaldo.pendente(contrato.saldoRestante);
        contrato.statusPagamentoFinal = contrato.pagamentoFinal.getStatus();
        contrato.adicionarHistorico(ContratoEventoTipo.CRIADO, "Contrato criado.", contrato.dataEmissao);
        return contrato;
    }

    /**
     * Atualiza uma proposta ainda nao assinada.
     *
     * <p>Rascunhos sao editados normalmente. Contratos pendentes ou expirados
     * representam uma proposta enviada e ainda sem aceite: a edicao invalida o
     * link aberto e devolve o contrato para rascunho. Contratos aceitos,
     * cancelados ou substituidos nao passam por aqui.
     */
    public void atualizar(DadosContrato dados) {
        validarAtualizacaoProposta();
        boolean invalidarLink = statusAceite == StatusAceite.PENDENTE
                || statusAceite == StatusAceite.EXPIRADO
                || solicitacaoAtualId != null;

        aplicarDados(dados);
        if (pagamento == null) {
            pagamento = PagamentoEntrada.pendente(dados.valorEntrada(), dados.percentualEntrada());
        } else {
            pagamento.redefinir(valorEntrada, percentualEntrada);
        }
        statusPagamento = pagamento.getStatus();
        saldoRestante = CalculadoraPagamento.saldoRestante(valorTotal, valorEntrada);
        if (pagamentoFinal == null) {
            pagamentoFinal = PagamentoSaldo.pendente(saldoRestante);
        } else {
            pagamentoFinal.redefinirValor(saldoRestante);
        }
        statusPagamentoFinal = pagamentoFinal.getStatus();

        if (invalidarLink) {
            this.statusAceite = StatusAceite.RASCUNHO;
            this.solicitacaoAtualId = null;
            this.dataValidade = null;
            adicionarHistorico(ContratoEventoTipo.LINK_CANCELADO,
                    "Link de aceite invalidado pela edicao da proposta.", Instant.now());
        }

        adicionarHistorico(ContratoEventoTipo.ATUALIZADO, "Contrato atualizado.", Instant.now());
        auditoria.marcarAtualizacao();
    }

    /**
     * Valida se o contrato pode ser editado enquanto proposta.
     *
     * <p>Pagamento confirmado exige estorno ou credito antes da edicao; contratos
     * aceitos exigem substituicao.
     */
    public void validarAtualizacaoProposta() {
        switch (statusAceite) {
            case ACEITO -> throw new RegraDeNegocioException("CONTRATO_ACEITO",
                    "Contrato aceito nao pode ser editado. Use a substituicao de contrato.");
            case SUBSTITUIDO -> throw new RegraDeNegocioException("CONTRATO_SUBSTITUIDO",
                    "Contrato substituido nao pode ser editado.");
            case CANCELADO -> throw new RegraDeNegocioException("CONTRATO_CANCELADO",
                    "Contrato cancelado nao pode ser editado.");
            default -> {
                // RASCUNHO, PENDENTE e EXPIRADO sao propostas editaveis.
            }
        }

        boolean entradaConfirmada = pagamento != null
                && pagamento.getStatus() == PagamentoStatus.CONFIRMADO;
        boolean saldoConfirmado = pagamentoFinal != null
                && pagamentoFinal.getStatus() == PagamentoStatus.CONFIRMADO;
        if (entradaConfirmada || saldoConfirmado) {
            throw new RegraDeNegocioException("CONTRATO_COM_PAGAMENTO",
                    "O contrato possui pagamento confirmado. Registre estorno ou credito antes de editar a proposta.");
        }
    }

    /** Duplica o contrato como novo rascunho, sem aceite, link ou comprovantes. */
    public Contrato duplicar(String novoNumero) {
        Contrato duplicado = new Contrato();
        duplicado.id = UUID.randomUUID().toString();
        duplicado.numero = novoNumero;
        duplicado.clienteId = clienteId;
        duplicado.agendamentoId = agendamentoId;
        duplicado.pacoteId = pacoteId;
        duplicado.clienteNome = clienteNome != null
                ? clienteNome
                : snapshot == null || snapshot.cliente() == null ? null : snapshot.cliente().nome();
        duplicado.pacoteNome = pacoteNome != null
                ? pacoteNome
                : snapshot == null || snapshot.pacote() == null ? null : snapshot.pacote().nome();
        duplicado.modeloId = modeloId;
        duplicado.titulo = titulo;
        duplicado.clausulas = List.copyOf(clausulas == null ? List.of() : clausulas);
        duplicado.clausulasModelo = List.copyOf(clausulasModelo == null ? List.of() : clausulasModelo);
        duplicado.snapshot = snapshot;
        duplicado.valorTotal = valorTotal;
        duplicado.valorEntrada = valorEntrada;
        duplicado.percentualEntrada = percentualEntrada;
        duplicado.saldoRestante = saldoRestante;
        duplicado.formaPagamento = formaPagamento;
        duplicado.condicoesPagamento = condicoesPagamento;
        duplicado.observacoes = observacoes;
        duplicado.dataEmissao = Instant.now();
        duplicado.statusAceite = StatusAceite.RASCUNHO;
        duplicado.pagamento = PagamentoEntrada.pendente(valorEntrada, percentualEntrada);
        duplicado.statusPagamento = duplicado.pagamento.getStatus();
        duplicado.pagamentoFinal = PagamentoSaldo.pendente(saldoRestante);
        duplicado.statusPagamentoFinal = duplicado.pagamentoFinal.getStatus();
        duplicado.historico = new ArrayList<>();
        duplicado.auditoria = Auditoria.iniciar();
        duplicado.adicionarHistorico(ContratoEventoTipo.DUPLICADO,
                "Duplicado de " + numero + ".", duplicado.dataEmissao);
        return duplicado;
    }

    // ------------------------------------------------------------------
    // Ciclo de vida do aceite
    // ------------------------------------------------------------------

    public void registrarLink(SolicitacaoAceite solicitacao) {
        if (statusAceite == StatusAceite.ACEITO
                || statusAceite == StatusAceite.CANCELADO
                || statusAceite == StatusAceite.SUBSTITUIDO) {
            throw new RegraDeNegocioException("CONTRATO_NAO_RECEBE_LINK",
                    "Contratos aceitos, cancelados ou substituidos nao podem gerar novos links de aceite.");
        }
        this.statusAceite = StatusAceite.PENDENTE;
        this.solicitacaoAtualId = solicitacao.getId();
        this.dataValidade = solicitacao.getExpiraEm();
        adicionarHistorico(ContratoEventoTipo.LINK_GERADO,
                "Link de aceite gerado com validade de %d dias.".formatted(
                        java.time.Duration.between(solicitacao.getCriadaEm(), solicitacao.getExpiraEm()).toDays()),
                Instant.now());
        auditoria.marcarAtualizacao();
    }

    public void registrarVisualizacao() {
        adicionarHistorico(ContratoEventoTipo.LINK_VISUALIZADO,
                "Link de aceite visualizado pelo cliente.", Instant.now());
        auditoria.marcarAtualizacao();
    }

    public void registrarAceite(DadosAceite dados, String clienteId, String solicitacaoId) {
        if (statusAceite == StatusAceite.CANCELADO) {
            throw new RegraDeNegocioException("CONTRATO_CANCELADO",
                    "Contrato cancelado nao pode receber aceite.");
        }
        boolean clienteNovo = clienteId != null && !clienteId.equals(this.clienteId);
        this.statusAceite = StatusAceite.ACEITO;
        this.aceite = dados;
        this.solicitacaoAtualId = solicitacaoId;
        if (clienteId != null) {
            this.clienteId = clienteId;
        }
        adicionarHistorico(ContratoEventoTipo.ACEITE_REGISTRADO,
                "Aceite registrado com protocolo %s.".formatted(dados.protocolo()), dados.aceitoEm());
        if (clienteNovo) {
            adicionarHistorico(ContratoEventoTipo.CLIENTE_VINCULADO,
                    "Cliente vinculado ao contrato.", Instant.now());
        }
        auditoria.marcarAtualizacao();
    }

    /**
     * Completa o documento quando o cliente preenche os dados no aceite de uma
     * reserva que nasceu sem cadastro. Mantem o restante do snapshot congelado.
     */
    public void completarDadosCliente(ContratoSnapshot snapshotAtualizado,
                                      List<ContratoClausula> clausulasAtualizadas) {
        if (snapshotAtualizado == null) {
            return;
        }
        this.snapshot = snapshotAtualizado;
        if (clausulasAtualizadas != null) {
            this.clausulas = List.copyOf(clausulasAtualizadas);
        }
        this.clienteNome = snapshotAtualizado.cliente() == null
                ? null
                : snapshotAtualizado.cliente().nome();
        auditoria.marcarAtualizacao();
    }

    /**
     * Atualiza a agenda de um contrato aceito sem exigir novo aceite.
     *
     * <p>O snapshot e as clausulas sao reescritos com a nova data, horario e
     * local. O status, os valores, os pagamentos e o aceite permanecem
     * inalterados; o evento fica registrado no historico.
     */
    public void remarcarAgendamento(ContratoSnapshot novoSnapshot,
                                    List<ContratoClausula> novasClausulas,
                                    String detalhe, Instant quando) {
        if (statusAceite != StatusAceite.ACEITO) {
            throw new RegraDeNegocioException("CONTRATO_NAO_REMARCAREL",
                    "Somente contratos aceitos podem ser remarcados.");
        }
        if (novoSnapshot == null) {
            throw new RegraDeNegocioException("SNAPSHOT_AUSENTE",
                    "O contrato nao possui snapshot para atualizar.");
        }
        this.snapshot = novoSnapshot;
        if (novasClausulas != null) {
            this.clausulas = List.copyOf(novasClausulas);
        }
        adicionarHistorico(ContratoEventoTipo.AGENDAMENTO_REMARCADO,
                detalhe == null || detalhe.isBlank()
                        ? "Atendimento remarcado."
                        : detalhe.trim(),
                quando == null ? Instant.now() : quando);
        auditoria.marcarAtualizacao();
    }

    public void expirar() {
        if (statusAceite != StatusAceite.PENDENTE) {
            return;
        }
        this.statusAceite = StatusAceite.EXPIRADO;
        adicionarHistorico(ContratoEventoTipo.LINK_EXPIRADO, "O link de aceite expirou.", Instant.now());
        auditoria.marcarAtualizacao();
    }

    public void reabrir() {
        if (statusAceite != StatusAceite.PENDENTE && statusAceite != StatusAceite.EXPIRADO) {
            throw new RegraDeNegocioException("CONTRATO_NAO_REABRIVEL",
                    "Somente contratos pendentes ou expirados podem ser reabertos.");
        }
        this.statusAceite = StatusAceite.RASCUNHO;
        this.solicitacaoAtualId = null;
        this.dataValidade = null;
        adicionarHistorico(ContratoEventoTipo.REABERTO, "Contrato reaberto como rascunho.", Instant.now());
        auditoria.marcarAtualizacao();
    }

    public void cancelarLink() {
        this.solicitacaoAtualId = null;
        this.dataValidade = null;
        if (statusAceite == StatusAceite.PENDENTE) {
            this.statusAceite = StatusAceite.RASCUNHO;
        }
        adicionarHistorico(ContratoEventoTipo.LINK_CANCELADO, "Link de aceite cancelado.", Instant.now());
        auditoria.marcarAtualizacao();
    }

    public void cancelar() {
        if (statusAceite == StatusAceite.ACEITO || statusAceite == StatusAceite.SUBSTITUIDO) {
            throw new RegraDeNegocioException("CONTRATO_ACEITO",
                    "Contrato aceito ou substituido nao pode ser cancelado por esta operacao.");
        }
        this.statusAceite = StatusAceite.CANCELADO;
        pagamento.cancelar();
        statusPagamento = pagamento.getStatus();
        pagamentoFinal.cancelar();
        statusPagamentoFinal = pagamentoFinal.getStatus();
        adicionarHistorico(ContratoEventoTipo.CONTRATO_CANCELADO, "Contrato cancelado pelo estudio.", Instant.now());
        auditoria.marcarAtualizacao();
    }

    /**
     * Cancela o envio de um contrato ainda nao assinado e desvincula o
     * agendamento para permitir a correcao.
     *
     * <p>Diferente de {@link #cancelar()}, este metodo nao derruba o ensaio:
     * o agendamento e liberado para edicao e para a emissao de um novo
     * contrato. Contratos aceitos nao passam por aqui; a evolucao prevista e a
     * substituicao de contrato.
     */
    public void cancelarEnvio(String motivo, String por, Instant quando) {
        if (statusAceite == StatusAceite.ACEITO) {
            throw new RegraDeNegocioException("CONTRATO_ACEITO",
                    "Contrato ja aceito nao pode ter o envio cancelado. Use a substituicao de contrato.");
        }
        if (statusAceite == StatusAceite.SUBSTITUIDO) {
            throw new RegraDeNegocioException("CONTRATO_SUBSTITUIDO",
                    "Contrato substituido nao pode ter o envio cancelado.");
        }
        if (possuiPagamentoRecebido()) {
            throw new RegraDeNegocioException("CONTRATO_COM_PAGAMENTO",
                    "O contrato possui pagamento confirmado. Registre estorno ou credito antes de cancelar o envio.");
        }
        if (motivo == null || motivo.isBlank()) {
            throw new RegraDeNegocioException("MOTIVO_CANCELAMENTO_OBRIGATORIO",
                    "Informe o motivo do cancelamento do envio.");
        }
        String motivoNormalizado = motivo.trim();
        if (motivoNormalizado.length() > 1000) {
            throw new RegraDeNegocioException("MOTIVO_CANCELAMENTO_LONGO",
                    "O motivo do cancelamento deve ter no maximo 1000 caracteres.");
        }

        Instant momento = quando == null ? Instant.now() : quando;
        if (statusAceite != StatusAceite.CANCELADO) {
            this.statusAceite = StatusAceite.CANCELADO;
            if (pagamento != null) {
                pagamento.cancelar();
                statusPagamento = pagamento.getStatus();
            }
            if (pagamentoFinal != null) {
                pagamentoFinal.cancelar();
                statusPagamentoFinal = pagamentoFinal.getStatus();
            }
            adicionarHistorico(ContratoEventoTipo.CONTRATO_ENVIO_CANCELADO,
                    "Envio cancelado: " + motivoNormalizado, momento);
        }

        this.solicitacaoAtualId = null;
        this.dataValidade = null;
        this.agendamentoId = null;
        this.motivoEncerramento = motivoNormalizado;
        this.encerradoEm = momento;
        this.encerradoPor = por == null || por.isBlank() ? "Equipe do estudio" : por.trim();
        auditoria.marcarAtualizacao();
    }

    /** Remove o vinculo com o agendamento preservando o contrato no historico. */
    public void desvincularAgendamento() {
        this.agendamentoId = null;
        auditoria.marcarAtualizacao();
    }

    /**
     * Encerra um contrato aceito porque ele foi substituido por outro.
     *
     * <p>O contrato antigo permanece intacto para auditoria; o novo contrato
     * recebe o credito dos valores ja pagos.
     */
    public void substituir(String novoContratoId, String novoNumero, String motivo,
                           String por, Instant quando) {
        if (statusAceite != StatusAceite.ACEITO) {
            throw new RegraDeNegocioException("CONTRATO_NAO_SUBSTITUIVEL",
                    "Somente contratos aceitos podem ser substituidos.");
        }
        if (novoContratoId == null || novoContratoId.isBlank()) {
            throw new RegraDeNegocioException("CONTRATO_SUBSTITUTO_OBRIGATORIO",
                    "Informe o novo contrato da substituicao.");
        }
        if (motivo == null || motivo.isBlank()) {
            throw new RegraDeNegocioException("MOTIVO_SUBSTITUICAO_OBRIGATORIO",
                    "Informe o motivo da substituicao do contrato.");
        }
        String motivoNormalizado = motivo.trim();
        if (motivoNormalizado.length() > 1000) {
            throw new RegraDeNegocioException("MOTIVO_SUBSTITUICAO_LONGO",
                    "O motivo da substituicao deve ter no maximo 1000 caracteres.");
        }

        Instant momento = quando == null ? Instant.now() : quando;
        this.statusAceite = StatusAceite.SUBSTITUIDO;
        this.substituidoPorId = novoContratoId;
        this.motivoEncerramento = motivoNormalizado;
        this.encerradoEm = momento;
        this.encerradoPor = por == null || por.isBlank() ? "Equipe do estudio" : por.trim();
        this.solicitacaoAtualId = null;
        this.dataValidade = null;
        adicionarHistorico(ContratoEventoTipo.CONTRATO_SUBSTITUIDO,
                "Contrato substituido por %s: %s".formatted(
                        novoNumero == null ? novoContratoId : novoNumero,
                        motivoNormalizado),
                momento);
        auditoria.marcarAtualizacao();
    }

    /**
     * Aplica no novo contrato o valor ja pago no contrato anterior.
     *
     * <p>O valor pago vira a entrada do novo contrato. Se cobrir o total, o
     * saldo fica isento; se houver excedente, ele fica registrado no historico
     * para reembolso ou credito manual.
     */
    public void transferirCredito(BigDecimal valorPago, String contratoAnteriorNumero,
                                 Instant quando, String por) {
        BigDecimal total = CalculadoraPagamento.normalizar(valorTotal);
        BigDecimal credito = CalculadoraPagamento.normalizar(valorPago);
        BigDecimal aplicado = credito.min(total);
        BigDecimal excedente = credito.subtract(aplicado).max(BigDecimal.ZERO);
        Instant momento = quando == null ? Instant.now() : quando;
        String responsavel = por == null || por.isBlank() ? "Substituicao de contrato" : por.trim();

        if (aplicado.signum() > 0) {
            this.valorEntrada = aplicado;
            this.percentualEntrada = CalculadoraPagamento.percentualEntrada(total, aplicado);
            this.saldoRestante = CalculadoraPagamento.saldoRestante(total, aplicado);

            PagamentoEntrada entrada = PagamentoEntrada.confirmada(
                    aplicado, this.percentualEntrada, momento, responsavel);
            entrada.observar("Credito transferido do contrato " + contratoAnteriorNumero + ".");
            this.pagamento = entrada;
            this.statusPagamento = entrada.getStatus();

            if (pagamentoFinal == null) {
                pagamentoFinal = PagamentoSaldo.pendente(saldoRestante);
            } else {
                pagamentoFinal.redefinirValor(saldoRestante);
            }
            if (saldoRestante.signum() <= 0) {
                pagamentoFinal.isentar();
            }
            this.statusPagamentoFinal = pagamentoFinal.getStatus();
        }

        String detalhe = "Substitui o contrato %s.".formatted(contratoAnteriorNumero);
        if (aplicado.signum() > 0) {
            detalhe += " Credito transferido de R$ %s.".formatted(aplicado.toPlainString());
        }
        if (excedente.signum() > 0) {
            detalhe += " Excedente de R$ %s para reembolso ou credito."
                    .formatted(excedente.toPlainString());
        }
        adicionarHistorico(ContratoEventoTipo.CONTRATO_SUBSTITUIDO, detalhe, momento);
        auditoria.marcarAtualizacao();
    }

    // ------------------------------------------------------------------
    // Pagamentos
    // ------------------------------------------------------------------

    public void registrarComprovante(ComprovantePagamento comprovante) {
        registrarComprovante(null, comprovante);
    }

    public void registrarComprovante(String arquivoId, ComprovantePagamento comprovante) {
        if (statusAceite == StatusAceite.CANCELADO) {
            throw new RegraDeNegocioException("CONTRATO_CANCELADO",
                    "Contrato cancelado nao aceita comprovante.");
        }
        pagamento.registrarComprovante(arquivoId, comprovante);
        statusPagamento = pagamento.getStatus();
        adicionarHistorico(ContratoEventoTipo.COMPROVANTE_ENVIADO,
                "Comprovante de pagamento enviado.", comprovante.enviadoEm());
        auditoria.marcarAtualizacao();
    }

    public void confirmarPagamento(Instant em, String por) {
        pagamento.confirmar(em, por);
        statusPagamento = pagamento.getStatus();
        adicionarHistorico(ContratoEventoTipo.PAGAMENTO_CONFIRMADO,
                "Entrada confirmada por %s.".formatted(por), em);
        auditoria.marcarAtualizacao();
    }

    public void rejeitarComprovante(String motivo, Instant em) {
        pagamento.rejeitar(new RejeicaoComprovante(motivo, em));
        statusPagamento = pagamento.getStatus();
        adicionarHistorico(ContratoEventoTipo.PAGAMENTO_REJEITADO,
                "Comprovante rejeitado: " + motivo, em);
        auditoria.marcarAtualizacao();
    }

    public void isentarEntrada() {
        pagamento.isentar();
        statusPagamento = pagamento.getStatus();
        adicionarHistorico(ContratoEventoTipo.PAGAMENTO_CONFIRMADO,
                "Entrada marcada como isenta.", Instant.now());
        auditoria.marcarAtualizacao();
    }

    public void registrarPagamentoFinal(BigDecimal valor, FormaPagamentoSaldo forma,
                                        Instant em, String por, String observacoes) {
        BigDecimal previsto = saldoRestante == null ? BigDecimal.ZERO : saldoRestante;
        if (previsto.signum() <= 0) {
            throw new RegraDeNegocioException("SALDO_FINAL_INEXISTENTE",
                    "Este contrato nao possui saldo final a receber.");
        }
        BigDecimal recebido = valor == null ? previsto : valor;
        if (recebido.compareTo(previsto) != 0) {
            throw new RegraDeNegocioException("SALDO_FINAL_INTEGRAL_OBRIGATORIO",
                    "O saldo final deve ser recebido integralmente (previsto: R$ "
                            + previsto.toPlainString() + ").");
        }
        pagamentoFinal.receber(recebido, forma, em, por, observacoes);
        statusPagamentoFinal = pagamentoFinal.getStatus();
        adicionarHistorico(ContratoEventoTipo.SALDO_RECEBIDO,
                "Saldo final de %s recebido via %s.".formatted(
                        recebido.toPlainString(),
                        forma == null ? "outro" : forma.getValor()),
                em);
        auditoria.marcarAtualizacao();
    }

    public void isentarPagamentoFinal() {
        pagamentoFinal.isentar();
        statusPagamentoFinal = pagamentoFinal.getStatus();
        adicionarHistorico(ContratoEventoTipo.SALDO_ISENTO, "Saldo final marcado como isento.", Instant.now());
        auditoria.marcarAtualizacao();
    }

    public void reabrirPagamentoFinal() {
        if (statusPagamentoFinal == PagamentoStatus.CONFIRMADO) {
            throw new RegraDeNegocioException("SALDO_CONFIRMADO",
                    "Saldo final confirmado nao pode ser reaberto.");
        }
        pagamentoFinal.reabrir();
        statusPagamentoFinal = pagamentoFinal.getStatus();
        adicionarHistorico(ContratoEventoTipo.REABERTO, "Saldo final reaberto.", Instant.now());
        auditoria.marcarAtualizacao();
    }

    public void validarExclusao() {
        validarRascunho();
    }

    /**
     * Bloqueio de cancelamento de envio apenas quando ha dinheiro recebido.
     *
     * <p>Entrada/saldo ISENTO continuam quitados para entrega, mas nao sao
     * pagamento e nao devem impedir o cancelamento de um envio ainda sem
     * recebimento.
     */
    public boolean possuiPagamentoRecebido() {
        return (pagamento != null && pagamento.possuiValorRecebido())
                || (pagamentoFinal != null && pagamentoFinal.possuiValorRecebido());
    }

    public void adicionarHistorico(ContratoEventoTipo tipo, String detalhe) {
        adicionarHistorico(tipo, detalhe, Instant.now());
    }

    private void adicionarHistorico(ContratoEventoTipo tipo, String detalhe, Instant em) {
        if (historico == null) {
            historico = new ArrayList<>();
        }
        historico = new ArrayList<>(historico);
        historico.add(new ContratoEvento(UUID.randomUUID().toString(), tipo, em, detalhe));
    }

    private void validarRascunho() {
        if (statusAceite != StatusAceite.RASCUNHO) {
            throw new RegraDeNegocioException("CONTRATO_NAO_EDITAVEL",
                    "Somente contratos em rascunho podem ser alterados ou excluidos.");
        }
    }

    private void aplicarDados(DadosContrato dados) {
        this.clienteId = dados.clienteId();
        this.agendamentoId = dados.agendamentoId();
        this.pacoteId = dados.pacoteId();
        this.clienteNome = dados.snapshot() == null || dados.snapshot().cliente() == null
                ? null
                : dados.snapshot().cliente().nome();
        this.pacoteNome = dados.snapshot() == null || dados.snapshot().pacote() == null
                ? null
                : dados.snapshot().pacote().nome();
        this.modeloId = dados.modeloId();
        this.titulo = dados.titulo();
        this.clausulas = dados.clausulas() == null ? List.of() : List.copyOf(dados.clausulas());
        this.clausulasModelo = dados.clausulasModelo() == null ? List.of() : List.copyOf(dados.clausulasModelo());
        this.snapshot = dados.snapshot();
        this.valorTotal = CalculadoraPagamento.normalizar(dados.valorTotal());
        this.valorEntrada = CalculadoraPagamento.normalizar(dados.valorEntrada());
        this.percentualEntrada = CalculadoraPagamento.normalizar(dados.percentualEntrada());
        this.formaPagamento = dados.formaPagamento();
        this.condicoesPagamento = dados.condicoesPagamento();
        this.dataEmissao = dados.dataEmissao() == null ? Instant.now() : dados.dataEmissao();
        this.dataValidade = dados.dataValidade();
        this.observacoes = dados.observacoes();
    }
}
