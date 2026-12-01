package com.ranny.fotografia.support

import com.ranny.fotografia.agenda.model.Agendamento
import com.ranny.fotografia.agenda.model.BloqueioAgenda
import com.ranny.fotografia.agenda.model.CondicoesPacote
import com.ranny.fotografia.agenda.model.ContatoReserva
import com.ranny.fotografia.agenda.model.StatusAgendamento
import com.ranny.fotografia.agenda.model.TaxaDeslocamento
import com.ranny.fotografia.agenda.repository.AgendamentoRepository
import com.ranny.fotografia.agenda.repository.BloqueioAgendaRepository
import com.ranny.fotografia.cliente.model.Cliente
import com.ranny.fotografia.cliente.model.ClienteOrigem
import com.ranny.fotografia.cliente.repository.ClienteRepository
import com.ranny.fotografia.contrato.model.EstudioConfig
import com.ranny.fotografia.contrato.model.ModeloContrato
import com.ranny.fotografia.contrato.model.documento.ContratoClausula
import com.ranny.fotografia.contrato.repository.EstudioConfigRepository
import com.ranny.fotografia.contrato.repository.ModeloContratoRepository
import com.ranny.fotografia.pacote.model.FaixaFotoExtra
import com.ranny.fotografia.pacote.model.Pacote
import com.ranny.fotografia.pacote.model.PromocaoPacote
import com.ranny.fotografia.pacote.repository.PacoteRepository

import java.time.OffsetDateTime

/**
 * Fabrica de cenarios de teste.
 *
 * <p>PATTERN: Object Mother / Test Data Builder.
 *
 * <p>Recebe os repositorios por parametro (composicao), em vez de herdar uma
 * classe base de teste. Cada spec escolhe apenas os dados que precisa e
 * sobrescreve os defaults.
 */
final class Cenario {

    private Cenario() {
    }

    static Cliente cliente(ClienteRepository repository,
                           String nome = "Marina Teste",
                           String whatsapp = "(11) 99999-0000",
                           ClienteOrigem origem = ClienteOrigem.INSTAGRAM) {
        return repository.save(Cliente.criar(
                nome, whatsapp, "${nome.toLowerCase().replaceAll('\\s+', '.')}@teste.com",
                null, null, "São Paulo", origem, null))
    }

    static Pacote pacote(PacoteRepository repository,
                         String nome = "Pacote Teste",
                         BigDecimal valor = new BigDecimal("1000.00"),
                         int fotos = 20,
                         int videos = 1,
                         BigDecimal fotoExtra = new BigDecimal("50.00"),
                         PromocaoPacote promocao = null,
                         List<FaixaFotoExtra> faixas = List.of()) {
        return repository.save(Pacote.criar(
                nome, 90, valor, "Pacote de teste", "#7C3AED",
                ["${fotos} fotos tratadas".toString(), "${videos} vídeos inclusos".toString()],
                true, fotos, videos, fotoExtra, faixas, promocao))
    }

    static Pacote pacoteMisto(PacoteRepository repository,
                              String nome,
                              BigDecimal valor,
                              int fotos,
                              int fotosProntas,
                              int videos,
                              BigDecimal fotoExtra,
                              PromocaoPacote promocao = null,
                              List<FaixaFotoExtra> faixas = List.of()) {
        return repository.save(Pacote.criar(
                nome, 90, valor, "Pacote misto de teste", "#7C3AED",
                ["${fotos} fotos tratadas".toString(),
                 "${videos} vídeos inclusos".toString(),
                 "${fotosProntas} fotos já editadas".toString()],
                true, fotos, videos, fotoExtra, fotosProntas, faixas, promocao))
    }

    static Agendamento agendamento(AgendamentoRepository repository,
                                   Cliente cliente,
                                   Pacote pacote,
                                   OffsetDateTime inicio = amanhaAsDez(),
                                   StatusAgendamento status = StatusAgendamento.RESERVADO,
                                   TaxaDeslocamento taxaDeslocamento = TaxaDeslocamento.nenhuma()) {
        ContatoReserva contato = cliente == null
                ? ContatoReserva.de("Juliana Prado", "(11) 91234-5678")
                : ContatoReserva.de(cliente.nome, cliente.whatsapp)
        CondicoesPacote condicoes = CondicoesPacote.de(
                pacote.quantidadeFotosInclusas, pacote.quantidadeFotosProntasInclusas,
                pacote.quantidadeVideosInclusos,
                pacote.valorFotoExtra, pacote.valor, pacote.faixasFotoExtraSnapshot(), null)
        BigDecimal valorAcordado = pacote.valor.add(taxaDeslocamento.valorCobrado())
        return repository.save(Agendamento.criar(
                cliente?.id, contato, pacote.id, inicio, inicio.plusMinutes(pacote.duracaoMinutos),
                "Estúdio Teste", status, null,
                valorAcordado, valorAcordado.multiply(new BigDecimal("0.30")).setScale(2),
                new BigDecimal("30.00"), condicoes, taxaDeslocamento))
    }

    /** Reserva criada antes do cadastro: sem cliente e sem contato. */
    static Agendamento agendamentoSemClienteNemContato(AgendamentoRepository repository,
                                                       Pacote pacote,
                                                       OffsetDateTime inicio = amanhaAsDez(),
                                                       StatusAgendamento status = StatusAgendamento.RESERVADO) {
        CondicoesPacote condicoes = CondicoesPacote.de(
                pacote.quantidadeFotosInclusas, pacote.quantidadeFotosProntasInclusas,
                pacote.quantidadeVideosInclusos,
                pacote.valorFotoExtra, pacote.valor, pacote.faixasFotoExtraSnapshot(), null)
        BigDecimal valorAcordado = pacote.valor
        return repository.save(Agendamento.criar(
                null, null, pacote.id, inicio, inicio.plusMinutes(pacote.duracaoMinutos),
                "Estúdio Teste", status, null,
                valorAcordado, valorAcordado.multiply(new BigDecimal("0.30")).setScale(2),
                new BigDecimal("30.00"), condicoes, TaxaDeslocamento.nenhuma()))
    }

    static BloqueioAgenda bloqueio(BloqueioAgendaRepository repository,
                                   OffsetDateTime inicio,
                                   OffsetDateTime fim,
                                   boolean diaInteiro = false,
                                   String motivo = "Indisponibilidade da equipe") {
        return repository.save(BloqueioAgenda.criar(inicio, fim, diaInteiro, motivo))
    }

    static ModeloContrato modelo(ModeloContratoRepository repository) {
        return repository.save(ModeloContrato.criar(
                "Modelo de Teste",
                "Modelo usado nos testes",
                [
                        new ContratoClausula("cl-objeto", "1. Objeto",
                                "Serviços para {{cliente.nome}} no valor de {{contrato.valorTotal}}."),
                        new ContratoClausula("cl-pagamento", "2. Pagamento",
                                "Entrada de {{contrato.valorEntrada}} e saldo de {{contrato.saldoRestante}}.")
                ],
                true))
    }

    static EstudioConfig estudio(EstudioConfigRepository repository) {
        return repository.findById(EstudioConfig.ID)
                .orElseGet({ repository.save(EstudioConfig.padrao()) })
    }

    static EstudioConfig estudioComExtras(EstudioConfigRepository repository,
                                          String chavePixExtras = "pix-extras@teste.com",
                                          String instrucoesExtras =
                                                  "Pague as fotos extras via Pix e anexe o comprovante.") {
        EstudioConfig estudio = estudio(repository)
        estudio.atualizar(
                estudio.nome, estudio.razaoSocial, estudio.cnpj, estudio.endereco,
                estudio.cidade, estudio.estado, estudio.email, estudio.telefone,
                estudio.responsavel, estudio.site, estudio.foro,
                estudio.percentualEntradaPadrao, estudio.chavePix,
                estudio.instrucoesPagamento, chavePixExtras, instrucoesExtras,
                estudio.prazoPagamentoDias)
        return repository.saveAndFlush(estudio)
    }

    static OffsetDateTime amanhaAsDez() {
        return OffsetDateTime.now()
                .plusDays(1)
                .withHour(10).withMinute(0).withSecond(0).withNano(0)
    }
}
