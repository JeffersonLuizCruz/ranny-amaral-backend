package com.ranny.fotografia.contrato

import com.ranny.fotografia.agenda.model.StatusAgendamento
import com.ranny.fotografia.agenda.repository.AgendamentoRepository
import com.ranny.fotografia.cliente.repository.ClienteRepository
import com.ranny.fotografia.contrato.repository.ContratoRepository
import com.ranny.fotografia.contrato.model.documento.StatusAceite
import com.ranny.fotografia.contrato.model.documento.StatusSolicitacaoAceite
import com.ranny.fotografia.contrato.repository.EstudioConfigRepository
import com.ranny.fotografia.contrato.repository.ModeloContratoRepository
import com.ranny.fotografia.contrato.repository.SolicitacaoAceiteRepository
import com.ranny.fotografia.pacote.repository.PacoteRepository
import com.ranny.fotografia.shared.model.PagamentoStatus
import com.ranny.fotografia.support.Cenario
import com.ranny.fotografia.support.JsonCorpo
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import spock.lang.Specification

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*

/**
 * Verifica a integracao contrato -> agenda via eventos.
 *
 * <p>Este spec NAO usa {@code @Transactional}: o listener
 * {@code @ApplicationModuleListener} so roda depois do commit da transacao do
 * contrato. Por isso os dados sao persistidos de verdade e limpos no
 * {@code cleanup:}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ContratoAgendaSyncSpec extends Specification {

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

    def cleanup() {
        solicitacaoRepository.deleteAll()
        contratoRepository.deleteAll()
        agendamentoRepository.deleteAll()
        clienteRepository.deleteAll()
        pacoteRepository.deleteAll()
        modeloRepository.deleteAll()
        estudioRepository.deleteAll()
    }

    /** Aguarda a entrega assíncrona do evento (registro durável). */
    private static void aguardar(Closure<Boolean> condicao) {
        long limite = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < limite) {
            if (condicao.call()) return
            Thread.sleep(50)
        }
        throw new AssertionError('Condição não satisfeita dentro do prazo de 5s')
    }

    def "excluir contrato rascunho desvincula o agendamento"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacote = Cenario.pacote(pacoteRepository)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote)

        when:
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

        aguardar { agendamentoRepository.findById(agendamento.id).get().contratoId == contrato.id }

        then:
        agendamentoRepository.findById(agendamento.id).get().contratoId == contrato.id

        when:
        mockMvc.perform(delete("/api/v1/contratos/${contrato.id}"))
                .andExpect(status().isNoContent())

        aguardar { agendamentoRepository.findById(agendamento.id).get().contratoId == null }

        then:
        agendamentoRepository.findById(agendamento.id).get().contratoId == null
    }

    def "aceite de reserva sem cadastro vincula o cliente ao agendamento"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def pacote = Cenario.pacote(pacoteRepository)
        def agendamento = Cenario.agendamentoSemClienteNemContato(agendamentoRepository, pacote)

        when:
        def contrato = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        modeloId         : modelo.id,
                        agendamentoId    : agendamento.id,
                        pacoteId         : pacote.id,
                        valorTotal       : 1000.00,
                        percentualEntrada: 30.00
                ])))
                .andExpect(status().isCreated())
                .andReturn())

        def link = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos/${contrato.id}/links-aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())
                .andReturn())

        mockMvc.perform(post("/api/v1/public/contratos/${link.token}/aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        nomeCompleto : "Juliana Prado",
                        tipoDocumento: "cpf",
                        documento    : "123.456.789-00",
                        cidade       : "São Paulo",
                        whatsapp     : "(11) 91234-5678"
                ])))
                .andExpect(status().isOk())

        aguardar { agendamentoRepository.findById(agendamento.id).get().clienteId != null }

        then:
        def clienteId = agendamentoRepository.findById(agendamento.id).get().clienteId
        clienteId != null
        clienteRepository.findById(clienteId).get().nome == "Juliana Prado"
    }

    def "sincroniza contrato, aceite e pagamento com o agendamento"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacote = Cenario.pacote(pacoteRepository)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote)

        when:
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

        aguardar { agendamentoRepository.findById(agendamento.id).get().contratoId == contrato.id }
        def aposCriacao = agendamentoRepository.findById(agendamento.id).get()

        then:
        aposCriacao.contratoId == contrato.id
        aposCriacao.status == StatusAgendamento.RESERVADO

        when:
        def link = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos/${contrato.id}/links-aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())
                .andReturn())

        mockMvc.perform(post("/api/v1/public/contratos/${link.token}/aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        nomeCompleto : cliente.nome,
                        tipoDocumento: "cpf",
                        documento    : "123.456.789-00",
                        cidade       : "São Paulo",
                        whatsapp     : cliente.whatsapp
                ])))
                .andExpect(status().isOk())

        def aposAceite = agendamentoRepository.findById(agendamento.id).get()

        then:
        aposAceite.status == StatusAgendamento.RESERVADO

        when:
        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/pagamento/confirmar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([confirmadoPor: "Equipe do estudio"])))
                .andExpect(status().isOk())

        aguardar {
            agendamentoRepository.findById(agendamento.id).get().status == StatusAgendamento.CONFIRMADO
        }
        def aposPagamento = agendamentoRepository.findById(agendamento.id).get()

        then:
        aposPagamento.status == StatusAgendamento.CONFIRMADO
        aposPagamento.pagamentoEntrada.status == PagamentoStatus.CONFIRMADO
    }

    def "cancelar envio de contrato pendente desvincula e libera o agendamento"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacote = Cenario.pacote(pacoteRepository)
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

        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/links-aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())

        aguardar { agendamentoRepository.findById(agendamento.id).get().contratoId == contrato.id }

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/cancelar-envio")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([motivo: "Contrato enviado para o cliente errado"])))
                .andExpect(status().isOk())
                .andReturn()

        then:
        def cancelado = JsonCorpo.mapa(resultado)
        cancelado.statusAceite == "cancelado"
        cancelado.agendamentoId == null
        cancelado.motivoEncerramento == "Contrato enviado para o cliente errado"
        solicitacaoRepository.findByContratoIdOrderByCriadaEmDesc(contrato.id)
                .every { it.status == StatusSolicitacaoAceite.CANCELADA }

        aguardar {
            def atual = agendamentoRepository.findById(agendamento.id).get()
            atual.contratoId == null && atual.status == StatusAgendamento.RESERVADO
        }
    }

    def "nao cancela envio de contrato aceito"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacote = Cenario.pacote(pacoteRepository)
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

        def link = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos/${contrato.id}/links-aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())
                .andReturn())

        mockMvc.perform(post("/api/v1/public/contratos/${link.token}/aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        nomeCompleto : cliente.nome,
                        tipoDocumento: "cpf",
                        documento    : "123.456.789-00",
                        cidade       : "São Paulo",
                        whatsapp     : cliente.whatsapp
                ])))
                .andExpect(status().isOk())

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/cancelar-envio")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([motivo: "Erro operacional"])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "CONTRATO_ACEITO"
    }

    def "nao cancela envio de contrato com pagamento confirmado"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacote = Cenario.pacote(pacoteRepository)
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

        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/links-aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())

        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/pagamento/confirmar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([confirmadoPor: "Equipe do estudio"])))
                .andExpect(status().isOk())

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/cancelar-envio")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([motivo: "Erro operacional"])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "CONTRATO_COM_PAGAMENTO"
    }

    def "cancela envio de contrato com entrada isenta e sem pagamento recebido"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacote = Cenario.pacote(pacoteRepository)

        def contrato = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        modeloId         : modelo.id,
                        clienteId        : cliente.id,
                        pacoteId         : pacote.id,
                        valorTotal       : 1000.00,
                        valorEntrada     : 0.00,
                        percentualEntrada: 0.00
                ])))
                .andExpect(status().isCreated())
                .andReturn())

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/cancelar-envio")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([motivo: "Reserva sem pagamento"])))
                .andExpect(status().isOk())
                .andReturn()

        then:
        JsonCorpo.mapa(resultado).statusAceite == "cancelado"
    }

    def "cancelar envio recupera agendamento que foi cancelado pelo contrato"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacote = Cenario.pacote(pacoteRepository)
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

        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/links-aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())

        aguardar { agendamentoRepository.findById(agendamento.id).get().contratoId == contrato.id }

        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/cancelar"))
                .andExpect(status().isOk())

        aguardar { agendamentoRepository.findById(agendamento.id).get().status == StatusAgendamento.CANCELADO }

        when:
        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/cancelar-envio")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([motivo: "Corrigir contrato cancelado por engano"])))
                .andExpect(status().isOk())

        then:
        aguardar {
            def atual = agendamentoRepository.findById(agendamento.id).get()
            atual.contratoId == null && atual.status == StatusAgendamento.RESERVADO
        }
    }

    def "substitui contrato aceito transferindo o valor pago para o novo contrato"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacoteAntigo = Cenario.pacote(pacoteRepository, "Antigo", new BigDecimal("1000.00"))
        def pacoteNovo = Cenario.pacote(pacoteRepository, "Novo", new BigDecimal("1500.00"))
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacoteAntigo)

        def contrato = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        modeloId         : modelo.id,
                        clienteId        : cliente.id,
                        agendamentoId    : agendamento.id,
                        pacoteId         : pacoteAntigo.id,
                        valorTotal       : 1000.00,
                        percentualEntrada: 30.00
                ])))
                .andExpect(status().isCreated())
                .andReturn())

        def link = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos/${contrato.id}/links-aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())
                .andReturn())

        mockMvc.perform(post("/api/v1/public/contratos/${link.token}/aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        nomeCompleto : cliente.nome,
                        tipoDocumento: "cpf",
                        documento    : "123.456.789-00",
                        cidade       : "São Paulo",
                        whatsapp     : cliente.whatsapp
                ])))
                .andExpect(status().isOk())

        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/pagamento/confirmar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([confirmadoPor: "Equipe do estudio"])))
                .andExpect(status().isOk())

        aguardar { agendamentoRepository.findById(agendamento.id).get().status == StatusAgendamento.CONFIRMADO }

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/substituir")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        motivo      : "Cliente trocou para o pacote novo",
                        novoContrato: [
                                modeloId         : modelo.id,
                                clienteId        : cliente.id,
                                agendamentoId    : agendamento.id,
                                pacoteId         : pacoteNovo.id,
                                valorTotal       : 1500.00,
                                percentualEntrada: 30.00
                        ]
                ])))
                .andExpect(status().isOk())
                .andReturn()

        then:
        def novo = JsonCorpo.mapa(resultado)
        novo.id
        novo.statusAceite == "rascunho"
        novo.agendamentoId == agendamento.id
        novo.valorTotal == 1500.0d
        novo.valorEntrada == 300.0d
        novo.saldoRestante == 1200.0d
        novo.pagamento.status == "confirmado"
        novo.pagamentoFinal.status == "pendente"
        novo.snapshot.pacote.nome == "Novo"
        novo.snapshot.agendamento.valorAcordado == 1500.0d

        and:
        def antigoPersistido = contratoRepository.findById(contrato.id).get()
        antigoPersistido.statusAceite == StatusAceite.SUBSTITUIDO
        antigoPersistido.substituidoPorId == novo.id

        and:
        aguardar {
            def atual = agendamentoRepository.findById(agendamento.id).get()
            atual.contratoId == novo.id
                    && atual.pacoteId == pacoteNovo.id
                    && atual.valorAcordado == new BigDecimal("1500.00")
                    && atual.valorEntrada == new BigDecimal("300.00")
                    && atual.saldoRestante == new BigDecimal("1200.00")
                    && atual.status == StatusAgendamento.RESERVADO
        }
    }

    def "nao substitui contrato que ainda nao foi aceito"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacote = Cenario.pacote(pacoteRepository)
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

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/substituir")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        motivo      : "Erro operacional",
                        novoContrato: [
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
        JsonCorpo.mapa(resultado).codigo == "CONTRATO_NAO_SUBSTITUIVEL"
    }

    def "nao substitui contrato de agendamento realizado"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacote = Cenario.pacote(pacoteRepository)
        def agendamento = Cenario.agendamento(
                agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.REALIZADO)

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

        def link = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/contratos/${contrato.id}/links-aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())
                .andReturn())

        mockMvc.perform(post("/api/v1/public/contratos/${link.token}/aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        nomeCompleto : cliente.nome,
                        tipoDocumento: "cpf",
                        documento    : "123.456.789-00",
                        cidade       : "São Paulo",
                        whatsapp     : cliente.whatsapp
                ])))
                .andExpect(status().isOk())

        when:
        def resultado = mockMvc.perform(post("/api/v1/contratos/${contrato.id}/substituir")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        motivo      : "Troca de pacote",
                        novoContrato: [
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
        JsonCorpo.mapa(resultado).codigo == "AGENDAMENTO_NAO_SUBSTITUIVEL"
    }

    def "permite editar o agendamento enquanto o contrato esta em rascunho"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacote = Cenario.pacote(pacoteRepository)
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

        aguardar { agendamentoRepository.findById(agendamento.id).get().contratoId == contrato.id }

        when:
        def resultado = mockMvc.perform(put("/api/v1/agenda/${agendamento.id}")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        clienteId     : cliente.id,
                        pacoteId      : pacote.id,
                        dataHoraInicio: agendamento.dataHoraInicio.toString(),
                        dataHoraFim   : agendamento.dataHoraFim.toString(),
                        local         : "Estúdio atualizado"
                ])))
                .andExpect(status().isOk())
                .andReturn()

        then:
        JsonCorpo.mapa(resultado).local == "Estúdio atualizado"
    }

    def "bloqueia edicao do agendamento enquanto o contrato esta pendente"() {
        given:
        def modelo = Cenario.modelo(modeloRepository)
        def cliente = Cenario.cliente(clienteRepository)
        def pacote = Cenario.pacote(pacoteRepository)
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

        mockMvc.perform(post("/api/v1/contratos/${contrato.id}/links-aceite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())

        aguardar { agendamentoRepository.findById(agendamento.id).get().contratoId == contrato.id }

        when:
        def resultado = mockMvc.perform(put("/api/v1/agenda/${agendamento.id}")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        clienteId     : cliente.id,
                        pacoteId      : pacote.id,
                        dataHoraInicio: agendamento.dataHoraInicio.toString(),
                        dataHoraFim   : agendamento.dataHoraFim.toString(),
                        local         : agendamento.local
                ])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "CONTRATO_PENDENTE_NAO_EDITAVEL"
        agendamentoRepository.findById(agendamento.id).get().pacoteId == pacote.id
    }
}
