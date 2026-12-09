package com.ranny.fotografia.contrato.api

import com.ranny.fotografia.agenda.model.StatusAgendamento
import com.ranny.fotografia.agenda.model.TaxaDeslocamento
import com.ranny.fotografia.agenda.repository.AgendamentoRepository
import com.ranny.fotografia.agenda.repository.BloqueioAgendaRepository
import com.ranny.fotografia.arquivo.storage.FakeObjectStorage
import com.ranny.fotografia.cliente.model.Cliente
import com.ranny.fotografia.cliente.repository.ClienteRepository
import com.ranny.fotografia.contrato.model.ModeloContrato
import com.ranny.fotografia.contrato.model.documento.StatusSolicitacaoAceite
import com.ranny.fotografia.contrato.repository.ContratoRepository
import com.ranny.fotografia.contrato.repository.EstudioConfigRepository
import com.ranny.fotografia.contrato.repository.ModeloContratoRepository
import com.ranny.fotografia.contrato.repository.SolicitacaoAceiteRepository
import com.ranny.fotografia.pacote.model.Pacote
import com.ranny.fotografia.pacote.repository.PacoteRepository
import com.ranny.fotografia.support.Cenario
import com.ranny.fotografia.support.JsonCorpo
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.transaction.annotation.Transactional
import spock.lang.Specification
import spock.lang.Unroll

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*

/** Spec de integracao HTTP dos contratos administrativos. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ContratoControllerSpec extends Specification {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo")

    @Autowired
    MockMvc mockMvc

    @Autowired
    ContratoRepository contratoRepository

    @Autowired
    SolicitacaoAceiteRepository solicitacaoRepository

    @Autowired
    ModeloContratoRepository modeloRepository

    @Autowired
    EstudioConfigRepository estudioRepository

    @Autowired
    ClienteRepository clienteRepository

    @Autowired
    PacoteRepository pacoteRepository

    @Autowired
    AgendamentoRepository agendamentoRepository

    @Autowired
    BloqueioAgendaRepository bloqueioAgendaRepository

    @Autowired
    FakeObjectStorage storage

    ModeloContrato modelo
    Cliente cliente
    Pacote pacote

    def setup() {
        modelo = Cenario.modelo(modeloRepository)
        cliente = Cenario.cliente(clienteRepository)
        pacote = Cenario.pacote(pacoteRepository)
        Cenario.estudio(estudioRepository)
    }

    def "cria contrato em rascunho com snapshot e clausulas resolvidas"() {
        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(corpoPadrao())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.statusAceite').value("rascunho"))
                .andExpect(jsonPath('$.statusEntrada').value("pendente"))
                .andExpect(jsonPath('$.statusSaldoFinal').value("pendente"))
                .andExpect(jsonPath('$.entradaQuitada').value(false))
                .andExpect(jsonPath('$.saldoQuitado').value(false))
                .andExpect(jsonPath('$.quitado').value(false))
                .andExpect(jsonPath('$.valorRecebido').value(0.0d))
                .andExpect(jsonPath('$.valorPendente').value(1000.0d))
                .andExpect(jsonPath('$.valorEntrada').value(300.0d))
                .andExpect(jsonPath('$.saldoRestante').value(700.0d))
                .andExpect(jsonPath('$.snapshot.cliente.nome').value("Marina Teste"))
                .andReturn()

        then:
        def json = JsonCorpo.mapa(resultado)
        json.numero == "CT-${LocalDate.now(FUSO).year}-0001"
        json.clausulas[0].corpo.contains("Marina Teste")
        json.clausulas[0].corpo.contains("R\$")
        json.clausulasModelo[0].corpo.contains("{{cliente.nome}}")
        json.historico[0].tipo == "criado"
    }

    def "cria contrato de reserva sem cliente nem contato"() {
        given:
        def agendamento = Cenario.agendamentoSemClienteNemContato(agendamentoRepository, pacote)

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        modeloId         : modelo.id,
                        agendamentoId    : agendamento.id,
                        percentualEntrada: 30.00
                ])))
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.snapshot.cliente.nome').value("A preencher"))
                .andExpect(jsonPath('$.statusAceite').value("rascunho"))
                .andReturn()

        then:
        JsonCorpo.mapa(resultado).id
    }

    def "congela deslocamento repassado no snapshot e insere clausula de sistema"() {
        given:
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), com.ranny.fotografia.agenda.model.StatusAgendamento.RESERVADO,
                TaxaDeslocamento.de(new BigDecimal("50.00"), true))

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        modeloId         : modelo.id,
                        agendamentoId    : agendamento.id,
                        percentualEntrada: 30.00
                ])))
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.valorTotal').value(1050.0d))
                .andExpect(jsonPath('$.valorEntrada').value(315.0d))
                .andExpect(jsonPath('$.saldoRestante').value(735.0d))
                .andExpect(jsonPath('$.snapshot.deslocamento.valor').value(50.0d))
                .andExpect(jsonPath('$.snapshot.deslocamento.repassado').value(true))
                .andExpect(jsonPath('$.snapshot.deslocamento.valorCobrado').value(50.0d))
                .andExpect(jsonPath('$.snapshot.deslocamento.valorAbsorvido').value(0.0d))
                .andReturn()

        then:
        def json = JsonCorpo.mapa(resultado)
        def clausula = json.clausulas.find { it.id == "cl-deslocamento-sistema" }
        clausula != null
        clausula.corpo.contains("50,00")
        clausula.corpo.contains("1.050,00")
    }

    def "registra deslocamento absorvido sem clausula no contrato"() {
        given:
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), com.ranny.fotografia.agenda.model.StatusAgendamento.RESERVADO,
                TaxaDeslocamento.de(new BigDecimal("50.00"), false))

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        modeloId         : modelo.id,
                        agendamentoId    : agendamento.id,
                        percentualEntrada: 30.00
                ])))
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.valorTotal').value(1000.0d))
                .andExpect(jsonPath('$.snapshot.deslocamento.valor').value(50.0d))
                .andExpect(jsonPath('$.snapshot.deslocamento.repassado').value(false))
                .andExpect(jsonPath('$.snapshot.deslocamento.valorCobrado').value(0.0d))
                .andExpect(jsonPath('$.snapshot.deslocamento.valorAbsorvido').value(50.0d))
                .andReturn()

        then:
        def json = JsonCorpo.mapa(resultado)
        json.clausulas.every { !it.id.contains("deslocamento") }
    }

    def "numera contratos sequencialmente por ano"() {
        when:
        def primeiro = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(corpoPadrao()))).andReturn())
        def segundo = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(corpoPadrao()))).andReturn())

        then:
        primeiro.numero.endsWith("-0001")
        segundo.numero.endsWith("-0002")
        primeiro.id != segundo.id
    }

    @Unroll
    def "rejeita contrato invalido quando #descricao"() {
        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(corpoPadrao() + ajuste)))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).campos*.campo.contains(campo)

        where:
        descricao                | ajuste                  | campo
        "o modelo esta vazio"    | [modeloId: ""]          | "modeloId"
        "o modelo esta nulo"     | [modeloId: null]        | "modeloId"
    }

    def "atualiza proposta pendente, invalida o link ativo e volta para rascunho"() {
        given:
        def contrato = criarContrato()
        def link = gerarLink(contrato.id)

        when:
        def resultado = mockMvc.perform(put("/api/v1/contratos/${contrato.id}")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(corpoPadrao() + [valorTotal: 1200.00])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.statusAceite').value("rascunho"))
                .andExpect(jsonPath('$.valorTotal').value(1200.0d))
                .andReturn()

        then:
        def json = JsonCorpo.mapa(resultado)
        json.solicitacaoAtualId == null
        json.dataValidade == null
        json.historico.find { it.tipo == "link_cancelado" }
        json.historico.find { it.tipo == "atualizado" }
        solicitacaoRepository.findById(link.id as String).get().status == StatusSolicitacaoAceite.CANCELADA
    }

    def "atualiza proposta expirada e volta para rascunho"() {
        given:
        def contrato = criarContrato()
        def link = gerarLink(contrato.id)
        def entidade = contratoRepository.findById(contrato.id as String).get()
        entidade.expirar()
        contratoRepository.saveAndFlush(entidade)

        when:
        def resultado = mockMvc.perform(put("/api/v1/contratos/${contrato.id}")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(corpoPadrao() + [valorTotal: 1200.00])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.statusAceite').value("rascunho"))
                .andReturn()

        then:
        JsonCorpo.mapa(resultado).dataValidade == null
        solicitacaoRepository.findById(link.id as String).get().status == StatusSolicitacaoAceite.CANCELADA
    }

    def "reabre saldo final quando a proposta passa de zero para valor a receber"() {
        given:
        def contrato = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(corpoPadrao() + [
                        valorEntrada    : 1000.00,
                        percentualEntrada: 100.00
                ])))
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.statusSaldoFinal').value("isento"))
                .andReturn())
        gerarLink(contrato.id)

        when:
        def resultado = mockMvc.perform(put("/api/v1/contratos/${contrato.id}")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(corpoPadrao() + [
                        valorTotal       : 1500.00,
                        valorEntrada     : 300.00,
                        percentualEntrada: 20.00
                ])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.saldoRestante').value(1200.0d))
                .andExpect(jsonPath('$.statusSaldoFinal').value("pendente"))
                .andReturn()

        then:
        JsonCorpo.mapa(resultado).statusAceite == "rascunho"
    }

    def "altera data, horario e local de contrato aceito mantendo o pagamento"() {
        given:
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote)
        def contrato = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        modeloId         : modelo.id,
                        clienteId        : cliente.id,
                        agendamentoId    : agendamento.id,
                        pacoteId         : pacote.id,
                        valorTotal       : 1000.00,
                        percentualEntrada: 30.00
                ])))
                .andExpect(status().isCreated())
                .andReturn())
        def link = gerarLink(contrato.id)
        aceitar(link.token)
        confirmarEntrada(contrato.id)

        def novoInicio = "2026-12-15T14:00:00-03:00"
        def novoFim = "2026-12-15T15:30:00-03:00"

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/alterar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        motivo        : "Cliente pediu para remarcar",
                        dataHoraInicio: novoInicio,
                        dataHoraFim   : novoFim,
                        local         : "Estúdio Novo",
                        novoContrato  : [
                                modeloId         : modelo.id,
                                clienteId        : cliente.id,
                                agendamentoId    : agendamento.id,
                                pacoteId         : pacote.id,
                                valorTotal       : 1000.00,
                                percentualEntrada: 30.00
                        ]
                ])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.statusAceite').value("rascunho"))
                .andExpect(jsonPath('$.snapshot.agendamento.local').value("Estúdio Novo"))
                .andExpect(jsonPath('$.pagamento.status').value("confirmado"))
                .andReturn()

        then:
        def novo = JsonCorpo.mapa(resultado)
        novo.valorEntrada == 300.0d
        novo.id
        contratoRepository.findById(contrato.id as String).get().statusAceite.getValor() == "substituido"

        def atualizado = agendamentoRepository.findById(agendamento.id).get()
        atualizado.contratoId == novo.id
        atualizado.dataHoraInicio.toInstant() == OffsetDateTime.parse(novoInicio).toInstant()
        atualizado.dataHoraFim.toInstant() == OffsetDateTime.parse(novoFim).toInstant()
        atualizado.local == "Estúdio Novo"
        atualizado.status == StatusAgendamento.RESERVADO
    }

    def "remarca contrato aceito sem criar novo contrato nem novo aceite"() {
        given:
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote)
        def contrato = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        modeloId         : modelo.id,
                        clienteId        : cliente.id,
                        agendamentoId    : agendamento.id,
                        pacoteId         : pacote.id,
                        valorTotal       : 1000.00,
                        percentualEntrada: 30.00
                ])))
                .andExpect(status().isCreated())
                .andReturn())
        def link = gerarLink(contrato.id)
        aceitar(link.token)
        confirmarEntrada(contrato.id)
        def statusAntes = agendamentoRepository.findById(agendamento.id).get().status

        def novoInicio = "2026-12-17T09:00:00-03:00"
        def novoFim = "2026-12-17T10:30:00-03:00"

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/remarcar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        motivo        : "Cliente pediu para mudar o horario",
                        dataHoraInicio: novoInicio,
                        dataHoraFim   : novoFim,
                        local         : "Estúdio Remarcado"
                ])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.id').value(contrato.id))
                .andExpect(jsonPath('$.statusAceite').value("aceito"))
                .andExpect(jsonPath('$.snapshot.agendamento.local').value("Estúdio Remarcado"))
                .andExpect(jsonPath('$.pagamento.status').value("confirmado"))
                .andReturn()

        then:
        def remarcado = JsonCorpo.mapa(resultado)
        remarcado.id == contrato.id
        remarcado.valorTotal == 1000.0d
        remarcado.valorEntrada == 300.0d
        remarcado.historico.any { it.tipo == "agendamento_remarcado" }
        contratoRepository.findById(contrato.id as String).get().statusAceite.valor == "aceito"

        def atualizado = agendamentoRepository.findById(agendamento.id).get()
        atualizado.contratoId == contrato.id
        atualizado.dataHoraInicio.toInstant() == OffsetDateTime.parse(novoInicio).toInstant()
        atualizado.dataHoraFim.toInstant() == OffsetDateTime.parse(novoFim).toInstant()
        atualizado.local == "Estúdio Remarcado"
        atualizado.status == statusAntes
    }

    def "nao remarca contrato para horario bloqueado"() {
        given:
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote)
        def contrato = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        modeloId         : modelo.id,
                        clienteId        : cliente.id,
                        agendamentoId    : agendamento.id,
                        pacoteId         : pacote.id,
                        valorTotal       : 1000.00,
                        percentualEntrada: 30.00
                ])))
                .andExpect(status().isCreated())
                .andReturn())
        def link = gerarLink(contrato.id)
        aceitar(link.token)
        confirmarEntrada(contrato.id)
        def snapshotAntes = contratoRepository.findById(contrato.id as String).get().snapshot
        def inicioAntes = agendamentoRepository.findById(agendamento.id).get().dataHoraInicio

        def novoInicio = "2026-12-18T09:00:00-03:00"
        def novoFim = "2026-12-18T10:30:00-03:00"
        Cenario.bloqueio(bloqueioAgendaRepository,
                OffsetDateTime.parse(novoInicio), OffsetDateTime.parse(novoFim))

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/remarcar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        dataHoraInicio: novoInicio,
                        dataHoraFim   : novoFim,
                        local         : "Estúdio Remarcado"
                ])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "HORARIO_BLOQUEADO"

        def contratoAtual = contratoRepository.findById(contrato.id as String).get()
        contratoAtual.statusAceite.valor == "aceito"
        contratoAtual.snapshot.agendamento.local == snapshotAntes.agendamento.local
        contratoAtual.snapshot.agendamento.dataHoraInicio.toInstant() ==
                snapshotAntes.agendamento.dataHoraInicio.toInstant()

        agendamentoRepository.findById(agendamento.id).get().dataHoraInicio.toInstant() ==
                inicioAntes.toInstant()
    }

    def "nao remarca contrato que ainda nao foi aceito"() {
        given:
        def contrato = criarContrato()

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/remarcar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        dataHoraInicio: "2026-12-19T09:00:00-03:00",
                        dataHoraFim   : "2026-12-19T10:30:00-03:00",
                        local         : "Estúdio Remarcado"
                ])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "CONTRATO_NAO_REMARCAREL"
    }

    def "nao altera contrato para horario bloqueado"() {
        given:
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote)
        def contrato = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        modeloId         : modelo.id,
                        clienteId        : cliente.id,
                        agendamentoId    : agendamento.id,
                        pacoteId         : pacote.id,
                        valorTotal       : 1000.00,
                        percentualEntrada: 30.00
                ])))
                .andExpect(status().isCreated())
                .andReturn())
        def link = gerarLink(contrato.id)
        aceitar(link.token)
        confirmarEntrada(contrato.id)

        def novoInicio = "2026-12-16T14:00:00-03:00"
        def novoFim = "2026-12-16T15:30:00-03:00"
        Cenario.bloqueio(bloqueioAgendaRepository,
                OffsetDateTime.parse(novoInicio), OffsetDateTime.parse(novoFim))

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/alterar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        motivo        : "Cliente pediu para remarcar",
                        dataHoraInicio: novoInicio,
                        dataHoraFim   : novoFim,
                        local         : "Estúdio Novo",
                        novoContrato  : [
                                modeloId         : modelo.id,
                                clienteId        : cliente.id,
                                agendamentoId    : agendamento.id,
                                pacoteId         : pacote.id,
                                valorTotal       : 1000.00,
                                percentualEntrada: 30.00
                        ]
                ])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "HORARIO_BLOQUEADO"
        // O teste roda dentro de uma transacao externa; o rollback do service
        // acontece no fim dela. Aqui validamos que o agendamento nao foi movido.
        agendamentoRepository.findById(agendamento.id).get().dataHoraInicio.toInstant() ==
                agendamento.dataHoraInicio.toInstant()
    }

    def "nao edita proposta pendente com pagamento confirmado"() {
        given:
        def contrato = criarContrato()
        def link = gerarLink(contrato.id)
        confirmarEntrada(contrato.id)

        when:
        def resultado = mockMvc.perform(put("/api/v1/contratos/${contrato.id}")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(corpoPadrao() + [valorTotal: 1200.00])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "CONTRATO_COM_PAGAMENTO"
        solicitacaoRepository.findById(link.id as String).get().status == StatusSolicitacaoAceite.PENDENTE
    }

    def "nao edita contrato aceito"() {
        given:
        def contrato = criarContrato()
        def link = gerarLink(contrato.id)
        aceitar(link.token)

        when:
        def resultado = mockMvc.perform(put("/api/v1/contratos/${contrato.id}")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(corpoPadrao() + [valorTotal: 1200.00])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "CONTRATO_ACEITO"
    }

    def "exclui rascunho e bloqueia exclusao depois de gerar link"() {
        given:
        def rascunho = criarContrato()
        def comLink = criarContrato()
        gerarLink(comLink.id)

        when:
        def exclusaoRascunho = mockMvc.perform(delete("/api/v1/contratos/${rascunho.id}")).andReturn()
        def exclusaoComLink = mockMvc.perform(delete("/api/v1/contratos/${comLink.id}")).andReturn()

        then:
        exclusaoRascunho.response.status == 204
        exclusaoComLink.response.status == 422
        contratoRepository.findById(rascunho.id).isEmpty()
        contratoRepository.findById(comLink.id).isPresent()
    }

    def "duplica contrato como novo rascunho sem aceite nem comprovante"() {
        given:
        def original = criarContrato()

        when:
        def duplicado = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos/${original.id}/duplicar"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.statusAceite').value("rascunho"))
                .andReturn())

        then:
        duplicado.id != original.id
        duplicado.numero != original.numero
        duplicado.aceite == null
        duplicado.solicitacaoAtualId == null
        duplicado.historico.find { it.tipo == "duplicado" }.detalhe.contains(original.numero as String)
    }

    def "lista os links de aceite do contrato"() {
        given:
        def contrato = criarContrato()
        def link = gerarLink(contrato.id)

        when:
        def resultado = mockMvc.perform(get("/api/v1/contratos/${contrato.id}/links-aceite"))
                .andExpect(status().isOk())
                .andReturn()

        then:
        def links = JsonCorpo.lista(resultado)
        links.size() == 1
        links[0].id == link.id
        links[0].token == link.token
    }

    def "gera link de aceite com validade padrao de sete dias"() {
        given:
        def contrato = criarContrato()

        when:
        def link = gerarLink(contrato.id)

        then:
        link.token
        link.status == "pendente"
        ChronoUnit.DAYS.between(Instant.parse(link.criadaEm as String), Instant.parse(link.expiraEm as String)) == 7
        def atualizado = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos/${contrato.id}")).andReturn())
        atualizado.statusAceite == "pendente"
        atualizado.solicitacaoAtualId == link.id
    }

    def "cancela link e devolve contrato para rascunho"() {
        given:
        def contrato = criarContrato()
        def link = gerarLink(contrato.id)

        when:
        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/links-aceite/${link.id}/cancelar"))
                .andExpect(status().isNoContent())

        then:
        def atualizado = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos/${contrato.id}")).andReturn())
        atualizado.statusAceite == "rascunho"
        atualizado.solicitacaoAtualId == null
        solicitacaoRepository.findById(link.id as String).get().status == StatusSolicitacaoAceite.CANCELADA
    }

    def "confirma a entrada do contrato"() {
        given:
        def contrato = criarContrato()

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/pagamento/confirmar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([confirmadoPor: "Ana Souza"])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.statusEntrada').value("confirmado"))
                .andExpect(jsonPath('$.entradaQuitada').value(true))
                .andExpect(jsonPath('$.valorRecebido').value(300.0d))
                .andExpect(jsonPath('$.valorPendente').value(700.0d))
                .andExpect(jsonPath('$.pagamento.confirmadoPor').value("Ana Souza"))
                .andReturn()

        then:
        JsonCorpo.mapa(resultado).pagamento.confirmadoEm
    }

    def "rejeita comprovante e registra o motivo"() {
        given:
        def contrato = criarContrato()

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/pagamento/rejeitar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([motivo: "Comprovante ilegivel"])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.statusEntrada').value("pendente"))
                .andExpect(jsonPath('$.pagamento.rejeicao.motivo').value("Comprovante ilegivel"))
                .andReturn()

        then:
        JsonCorpo.mapa(resultado).historico.find { it.tipo == "pagamento_rejeitado" }
    }

    def "isenta a entrada"() {
        given:
        def contrato = criarContrato()

        expect:
        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/pagamento/isentar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.statusEntrada').value("isento"))
    }

    def "registra o saldo final e permite reabrir quando nao confirmado"() {
        given:
        def contrato = criarContrato()
        confirmarEntrada(contrato.id)

        when:
        def recebido = mockMvc.perform(put("/api/v1/contratos/${contrato.id}/pagamento-final")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([valor: 700.00, formaPagamento: "dinheiro", recebidoPor: "Ana"])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.statusSaldoFinal').value("confirmado"))
                .andExpect(jsonPath('$.saldoQuitado').value(true))
                .andExpect(jsonPath('$.valorRecebido').value(1000.0d))
                .andExpect(jsonPath('$.valorPendente').value(0.0d))
                .andExpect(jsonPath('$.pagamentoFinal.formaPagamento').value("dinheiro"))
                .andReturn()

        def isento = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/pagamento-final/isentar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.statusSaldoFinal').value("isento"))
                .andReturn()

        def reaberto = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/pagamento-final/reabrir"))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.statusSaldoFinal').value("pendente"))
                .andReturn()

        then:
        receiptsValidos(recebido, isento, reaberto)
    }

    def "bloqueia saldo final enquanto a entrada esta pendente"() {
        given:
        def contrato = criarContrato()

        when:
        def resultado = mockMvc.perform(put("/api/v1/contratos/${contrato.id}/pagamento-final")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([valor: 700.00, formaPagamento: "dinheiro"])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "ENTRADA_PENDENTE"
    }

    def "marca o contrato como quitado quando entrada e saldo final estao confirmados"() {
        given:
        def contrato = criarContrato()
        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/pagamento/confirmar")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())

        when:
        def resultado = mockMvc.perform(put("/api/v1/contratos/${contrato.id}/pagamento-final")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([valor: 700.00, formaPagamento: "pix"])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.quitado').value(true))
                .andExpect(jsonPath('$.valorRecebido').value(1000.0d))
                .andExpect(jsonPath('$.valorPendente').value(0.0d))
                .andReturn()

        then:
        JsonCorpo.mapa(resultado).statusSaldoFinal == "confirmado"
    }

    def "rejeita saldo final parcial e mantem o pagamento pendente"() {
        given:
        def contrato = criarContrato()
        confirmarEntrada(contrato.id)

        when:
        mockMvc.perform(put("/api/v1/contratos/${contrato.id}/pagamento-final")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([valor: 100.00, formaPagamento: "dinheiro", recebidoPor: "Ana"])))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath('$.codigo').value("SALDO_FINAL_INTEGRAL_OBRIGATORIO"))

        then:
        def atual = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos/${contrato.id}")).andReturn())
        atual.statusSaldoFinal == "pendente"
        atual.pagamentoFinal.status == "pendente"
    }

    def "cancela contrato pendente e propaga o cancelamento aos pagamentos"() {
        given:
        def contrato = criarContrato()
        def link = gerarLink(contrato.id)

        when:
        def cancelado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/cancelar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.statusAceite').value("cancelado"))
                .andExpect(jsonPath('$.statusEntrada').value("cancelado"))
                .andExpect(jsonPath('$.statusSaldoFinal').value("cancelado"))
                .andReturn()

        then:
        JsonCorpo.mapa(cancelado).historico.find { it.tipo == "contrato_cancelado" }
        solicitacaoRepository.findById(link.id as String).get().status == StatusSolicitacaoAceite.CANCELADA
    }

    def "filtra contratos por status de aceite"() {
        given:
        def rascunho = criarContrato()
        def pendente = criarContrato()
        gerarLink(pendente.id)

        when:
        def resultadoPendentes = mockMvc.perform(get("/api/v1/contratos")
                .param("statusAceite", "pendente"))
                .andReturn()
        def resultadoRascunhos = mockMvc.perform(get("/api/v1/contratos")
                .param("statusAceite", "rascunho"))
                .andReturn()
        def pendentes = JsonCorpo.mapa(resultadoPendentes)
        def rascunhos = JsonCorpo.mapa(resultadoRascunhos)

        then:
        pendentes.itens.size() == 1
        pendentes.itens[0].id == pendente.id
        pendentes.totalItens == 1
        rascunhos.itens.size() == 1
        rascunhos.itens[0].id == rascunho.id
    }

    def "filtra contratos por status da entrada"() {
        given:
        def confirmado = criarContrato()
        criarContrato()
        mockMvc.perform(post("/api/v1/contratos/${confirmado.id}/pagamento/confirmar")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())

        when:
        def confirmados = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("statusEntrada", "confirmado")).andReturn())
        def pendentes = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("statusEntrada", "pendente")).andReturn())

        then:
        confirmados.itens.size() == 1
        confirmados.itens[0].id == confirmado.id
        pendentes.itens.size() == 1
    }

    def "filtra contratos por status do saldo final"() {
        given:
        def recebido = criarContrato()
        criarContrato()
        confirmarEntrada(recebido.id)
        mockMvc.perform(put("/api/v1/contratos/${recebido.id}/pagamento-final")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([valor: 700.00, formaPagamento: "pix"])))
                .andExpect(status().isOk())

        when:
        def confirmados = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("statusSaldoFinal", "confirmado")).andReturn())
        def pendentes = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("statusSaldoFinal", "pendente")).andReturn())

        then:
        confirmados.itens.size() == 1
        confirmados.itens[0].id == recebido.id
        pendentes.itens.size() == 1
        pendentes.itens[0].id != recebido.id
    }

    def "filtra fila de comprovante em analise"() {
        given:
        criarContrato()
        def comComprovante = criarContrato()
        def link = gerarLink(comComprovante.id)
        enviarComprovante(link.token)

        when:
        def resultado = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("situacao", "comprovante_em_analise")).andReturn())

        then:
        resultado.itens.size() == 1
        resultado.itens[0].id == comComprovante.id
        resultado.itens[0].pagamento.comprovante != null
    }

    def "filtra fila de rascunho apenas para contratos sem link"() {
        given:
        def rascunho = criarContrato()

        def comLink = criarContrato()
        gerarLink(comLink.id)

        def aceito = criarContrato()
        aceitar(gerarLink(aceito.id).token)

        when:
        def resultado = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("situacao", "rascunho")).andReturn())
        def ids = resultado.itens.collect { it.id }

        then:
        resultado.itens.size() == 1
        ids.contains(rascunho.id)
        !ids.contains(comLink.id)
        !ids.contains(aceito.id)
    }

    def "filtra fila de aguardando cliente unindo sem aceite e sem comprovante"() {
        given:
        def rascunho = criarContrato()

        def pendente = criarContrato()
        gerarLink(pendente.id)

        def expirado = criarContrato()
        gerarLink(expirado.id)
        def expiradoEntidade = contratoRepository.findById(expirado.id as String).get()
        expiradoEntidade.expirar()
        contratoRepository.saveAndFlush(expiradoEntidade)

        def aceitoSemComprovante = criarContrato()
        aceitar(gerarLink(aceitoSemComprovante.id).token)

        def rejeitado = criarContrato()
        def linkRejeitado = gerarLink(rejeitado.id)
        aceitar(linkRejeitado.token)
        enviarComprovante(linkRejeitado.token)
        mockMvc.perform(post("/api/v1/contratos/${rejeitado.id}/pagamento/rejeitar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([motivo: "Comprovante ilegivel."])))
                .andExpect(status().isOk())

        def comComprovante = criarContrato()
        enviarComprovante(gerarLink(comComprovante.id).token)

        when:
        def resultado = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("situacao", "aguardando_cliente")).andReturn())
        def ids = resultado.itens.collect { it.id }

        then:
        resultado.itens.size() == 4
        ids.contains(pendente.id)
        ids.contains(expirado.id)
        ids.contains(aceitoSemComprovante.id)
        ids.contains(rejeitado.id)
        !ids.contains(rascunho.id)
        !ids.contains(comComprovante.id)
    }

    def "aceita os nomes antigos das filas unificadas"() {
        given:
        def contrato = criarContrato()
        gerarLink(contrato.id)

        when:
        def antigoAceite = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("situacao", "aguardando_aceite")).andReturn())
        def antigoEntrada = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("situacao", "entrada_em_aberto")).andReturn())

        then:
        antigoAceite.itens*.id == [contrato.id]
        antigoEntrada.itens*.id == [contrato.id]
    }

    def "ordena comprovantes em analise do mais antigo para o mais recente"() {
        given:
        def maisAntigo = criarContrato()
        enviarComprovante(gerarLink(maisAntigo.id).token)

        def maisRecente = criarContrato()
        enviarComprovante(gerarLink(maisRecente.id).token)

        def entidadeAntiga = contratoRepository.findById(maisAntigo.id as String).get()
        entidadeAntiga.auditoria.marcarAtualizacaoEm(Instant.now().minus(2, ChronoUnit.DAYS))
        contratoRepository.saveAndFlush(entidadeAntiga)

        def entidadeRecente = contratoRepository.findById(maisRecente.id as String).get()
        entidadeRecente.auditoria.marcarAtualizacaoEm(Instant.now().minus(1, ChronoUnit.HOURS))
        contratoRepository.saveAndFlush(entidadeRecente)

        when:
        def resultado = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("situacao", "comprovante_em_analise")).andReturn())

        then:
        resultado.itens*.id == [maisAntigo.id, maisRecente.id]
    }

    def "busca contratos por #campo"() {
        given:
        def contrato = criarContrato()

        when:
        def resultado = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("q", termo))
                .andReturn())

        then:
        resultado.itens.size() == 1
        resultado.itens[0].id == contrato.id
        resultado.totalItens == 1

        where:
        campo           | termo
        "numero"        | "CT-"
        "nome cliente"  | "marina"
        "nome pacote"   | "pacote teste"
    }

    def "mantem nomes de cliente e pacote desnormalizados no contrato"() {
        given:
        def contrato = criarContrato()

        when:
        def salvo = contratoRepository.findById(contrato.id as String).get()

        then:
        salvo.clienteNome == "Marina Teste"
        salvo.pacoteNome == "Pacote Teste"
    }

    def "pagina contratos e informa os metadados"() {
        given:
        3.times { criarContrato() }

        when:
        def primeira = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("pagina", "0").param("tamanho", "2")).andReturn())
        def segunda = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/contratos")
                .param("pagina", "1").param("tamanho", "2")).andReturn())

        then:
        primeira.itens.size() == 2
        primeira.totalItens == 3
        primeira.totalPaginas == 2
        primeira.temProxima
        segunda.itens.size() == 1
        segunda.temAnterior
    }

    @Unroll
    def "rejeita paginacao de contratos quando #descricao"() {
        when:
        def resultado = mockMvc.perform(get("/api/v1/contratos")
                .param("pagina", pagina.toString())
                .param("tamanho", tamanho.toString()))
                .andReturn()

        then:
        resultado.response.status == 400
        JsonCorpo.mapa(resultado).codigo == "PAGINACAO_INVALIDA"

        where:
        descricao            | pagina | tamanho
        "a pagina e negativa" | -1     | 20
        "o tamanho e zero"    | 0      | 0
        "o tamanho e grande"  | 0      | 101
    }

    def "retorna 404 para contrato inexistente"() {
        expect:
        mockMvc.perform(get("/api/v1/contratos/ct-inexistente"))
                .andExpect(status().isNotFound())
    }

    private Map corpoPadrao() {
        return [
                modeloId         : modelo.id,
                clienteId        : cliente.id,
                pacoteId         : pacote.id,
                valorTotal       : 1000.00,
                percentualEntrada: 30.00
        ]
    }

    private Map criarContrato() {
        return JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(corpoPadrao())))
                .andExpect(status().isCreated())
                .andReturn())
    }

    private void confirmarEntrada(String contratoId) {
        mockMvc.perform(post("/api/v1/contratos/${contratoId}/pagamento/confirmar")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())
    }

    private Map gerarLink(String contratoId) {
        return JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos/${contratoId}/links-aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())
                .andReturn())
    }

    private Map aceitar(String token) {
        return JsonCorpo.mapa(mockMvc.perform(post("/api/v1/public/contratos/${token}/aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json(dadosAceite())))
                .andExpect(status().isOk())
                .andReturn())
    }

    private Map enviarComprovante(String token) {
        storage.simular(2048, "application/pdf", "%PDF-1.7\nconteudo".bytes)
        def inicio = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/public/contratos/${token}/comprovante/upload")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        nomeArquivo   : "comprovante.pdf",
                        mimeType      : "application/pdf",
                        tamanho       : 2048,
                        checksumSha256: "a" * 64
                ])))
                .andExpect(status().isOk())
                .andReturn())

        return JsonCorpo.mapa(mockMvc.perform(post("/api/v1/public/contratos/${token}/comprovante/upload/${inicio.arquivoId}/complete")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([partes: []])))
                .andExpect(status().isOk())
                .andReturn())
    }

    private static Map dadosAceite() {
        return [
                nomeCompleto     : "Marina Teste",
                tipoDocumento    : "cpf",
                documento        : "123.456.789-00",
                cidade           : "Sao Paulo",
                whatsapp         : "(11) 91234-5678",
                autorizaUsoImagem: true
        ]
    }

    private static boolean receiptsValidos(def recebido, def isento, def reaberto) {
        return JsonCorpo.mapa(recebido).pagamentoFinal.recebidoEm != null
                && JsonCorpo.mapa(isento).pagamentoFinal.formaPagamento == null
                && JsonCorpo.mapa(reaberto).pagamentoFinal.status == "pendente"
    }
}
