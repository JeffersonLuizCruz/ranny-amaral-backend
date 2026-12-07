package com.ranny.fotografia.contrato.model.documento;

import com.ranny.fotografia.shared.model.TipoDocumento;
import com.ranny.fotografia.shared.model.FaixaFotoExtraSnapshot;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * PATTERN: Snapshot / Memento.
 *
 * <p>O contrato congela os dados de cliente, pacote, agendamento e estudio no
 * momento da emissao. Se o cadastro mudar depois, o documento assinado continua
 * fiel ao que o cliente aceitou. O snapshot e imutavel e persistido como JSON.
 *
 * <p>Beneficios: seguranca juridica, reprodutibilidade do PDF e independencia
 * entre os modulos no momento da leitura.
 */
public record ContratoSnapshot(
        ClienteSnapshot cliente,
        PacoteSnapshot pacote,
        AgendamentoSnapshot agendamento,
        EstudioSnapshot estudio,
        DeslocamentoSnapshot deslocamento,
        int modeloVersao
) {

    /** Marcador usado quando a reserva nasce antes do cadastro do cliente. */
    public static final String CLIENTE_A_PREENCHER = "A preencher";

    /** Reconstroi o snapshot com os dados de cliente completados no aceite. */
    public ContratoSnapshot comCliente(ClienteSnapshot novoCliente) {
        return new ContratoSnapshot(novoCliente, pacote, agendamento, estudio,
                deslocamento, modeloVersao);
    }

    /** Reconstroi o snapshot com a nova janela do agendamento. */
    public ContratoSnapshot comAgendamento(AgendamentoSnapshot novoAgendamento) {
        return new ContratoSnapshot(cliente, pacote, novoAgendamento, estudio,
                deslocamento, modeloVersao);
    }

    public record ClienteSnapshot(
            String nome,
            String whatsapp,
            String email,
            String documento,
            TipoDocumento tipoDocumento,
            String cidade
    ) {
    }

    public record PacoteSnapshot(
            String nome,
            int duracaoMinutos,
            BigDecimal valor,
            List<String> itensInclusos,
            int quantidadeFotosInclusas,
            int quantidadeVideosInclusos,
            BigDecimal valorFotoExtra,
            List<FaixaFotoExtraSnapshot> faixasFotoExtra,
            PromocaoSnapshot promocaoAplicada,
            BigDecimal valorEfetivo
    ) {
        public PacoteSnapshot {
            itensInclusos = itensInclusos == null ? List.of() : List.copyOf(itensInclusos);
            faixasFotoExtra = faixasFotoExtra == null ? List.of() : List.copyOf(faixasFotoExtra);
        }
    }

    public record PromocaoSnapshot(BigDecimal valorPromocional, String rotulo) {
    }

    /**
     * Taxa de deslocamento congelada no contrato. {@code repassado} indica se o
     * valor compoe o total cobrado do cliente; quando absorvido, fica registrado
     * apenas para controle interno.
     */
    public record DeslocamentoSnapshot(
            BigDecimal valor,
            boolean repassado,
            BigDecimal valorCobrado,
            BigDecimal valorAbsorvido
    ) {
    }

    public record AgendamentoSnapshot(
            OffsetDateTime dataHoraInicio,
            OffsetDateTime dataHoraFim,
            String local,
            BigDecimal valorAcordado
    ) {
    }

    public record EstudioSnapshot(
            String nome,
            String razaoSocial,
            String cnpj,
            String endereco,
            String cidade,
            String estado,
            String email,
            String telefone,
            String responsavel,
            String site,
            String foro,
            BigDecimal percentualEntradaPadrao,
            String chavePix,
            String instrucoesPagamento,
            Integer prazoPagamentoDias
    ) {
    }
}
