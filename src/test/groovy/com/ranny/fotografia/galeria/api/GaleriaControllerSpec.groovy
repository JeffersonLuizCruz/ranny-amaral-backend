package com.ranny.fotografia.galeria.api

import com.ranny.fotografia.agenda.model.StatusAgendamento
import com.ranny.fotografia.agenda.repository.AgendamentoRepository
import com.ranny.fotografia.arquivo.storage.FakeObjectStorage
import com.ranny.fotografia.cliente.repository.ClienteRepository
import com.ranny.fotografia.galeria.model.MidiaStatus
import com.ranny.fotografia.galeria.model.MidiaTipo
import com.ranny.fotografia.contrato.repository.EstudioConfigRepository
import com.ranny.fotografia.galeria.repository.DownloadGaleriaRepository
import com.ranny.fotografia.galeria.repository.GaleriaRepository
import com.ranny.fotografia.galeria.repository.MidiaGaleriaRepository
import com.ranny.fotografia.pacote.model.FaixaFotoExtra
import com.ranny.fotografia.pacote.repository.PacoteRepository
import com.ranny.fotografia.shared.model.FormaPagamentoSaldo
import com.ranny.fotografia.shared.model.PagamentoEntrada
import com.ranny.fotografia.shared.model.PagamentoSaldo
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

import javax.imageio.ImageIO
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat
import java.util.zip.ZipInputStream

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class GaleriaControllerSpec extends Specification {

    @Autowired
    MockMvc mockMvc

    @Autowired
    ClienteRepository clienteRepository

    @Autowired
    PacoteRepository pacoteRepository

    @Autowired
    AgendamentoRepository agendamentoRepository

    @Autowired
    FakeObjectStorage storage

    @Autowired
    MidiaGaleriaRepository midiaRepository

    @Autowired
    GaleriaRepository galeriaRepository

    @Autowired
    DownloadGaleriaRepository downloadRepository

    @Autowired
    EstudioConfigRepository estudioRepository

    def "nao publica selecao de ensaio nao realizado"() {
        given:
        def cliente = Cenario.cliente(clienteRepository, "Cliente Nao Realizado")
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"), 1, 0)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.RESERVADO)

        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def resultado = mockMvc.perform(post("/api/v1/galerias/${galeria.id}/selecao/publicar"))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "ENSAIO_NAO_REALIZADO"
    }

    def "nao publica selecao com saldo final parcial"() {
        given:
        def cliente = Cenario.cliente(clienteRepository, "Cliente Saldo Parcial")
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"), 1, 0)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.REALIZADO)
        agendamento.atualizarPagamentoEntrada(
                new BigDecimal("300.00"), new BigDecimal("30.00"),
                PagamentoEntrada.confirmada(new BigDecimal("300.00"), new BigDecimal("30.00"),
                        Instant.now(), "Teste"))
        agendamento.atualizarPagamentoFinal(
                PagamentoSaldo.recebido(new BigDecimal("100.00"), FormaPagamentoSaldo.PIX,
                        Instant.now(), "Teste"))
        agendamentoRepository.saveAndFlush(agendamento)

        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def resultado = mockMvc.perform(post("/api/v1/galerias/${galeria.id}/selecao/publicar"))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "SALDO_PENDENTE"
    }

    def "publica selecao sem video mesmo com video incluso no pacote"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Sem Video", "edicao", 1, 1)

        when:
        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())
        def publico = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${link.token}"))
                .andExpect(status().isOk())
                .andReturn())
        def selecao = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/public/galerias/${link.token}/selecao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                fotoIds : [preparado.midiaId],
                                videoIds: []])))
                .andExpect(status().isOk())
                .andReturn())

        then:
        publico.galeria.videosInclusos == 1
        selecao.fotosSelecionadas == 1
        selecao.videosSelecionados == 0
    }

    def "aceita ate o limite de videos inclusos e rejeita excesso"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Video Opcional", "edicao", 1, 1)
        def video1 = enviarVideo(preparado.galeriaId, "video-1.mp4", "0000ftypisom-video-1".bytes)
        def video2 = enviarVideo(preparado.galeriaId, "video-2.mp4", "0000ftypisom-video-2".bytes)
        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def excesso = mockMvc.perform(
                post("/api/v1/public/galerias/${link.token}/selecao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                fotoIds : [preparado.midiaId],
                                videoIds: [video1, video2]])))
                .andReturn()
        def aceita = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/public/galerias/${link.token}/selecao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                fotoIds : [preparado.midiaId],
                                videoIds: [video1]])))
                .andExpect(status().isOk())
                .andReturn())

        then:
        excesso.response.status == 422
        JsonCorpo.mapa(excesso).codigo == "VIDEOS_INVALIDOS"
        aceita.videosSelecionados == 1
    }

    def "video sem cota no pacote fica baixavel assim que a galeria e publicada"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Video Sem Pacote")
        def videoId = enviarVideo(preparado.galeriaId, "video.mp4",
                "0000ftypisom-video".bytes)
        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def publico = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${link.token}"))
                .andExpect(status().isOk())
                .andReturn())
        def video = publico.midias.find { it.id == videoId }
        def download = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/public/galerias/${link.token}/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([midiaId: videoId, versao: "auto"])))
                .andExpect(status().isOk())
                .andReturn())

        then:
        publico.galeria.videosInclusos == 0
        video != null
        video.disponivelParaDownload
        video.liberadaEm == null
        download.url != null
    }

    def "publica galeria com menos videos enviados do que o pacote inclui"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Video Incompleto", "edicao", 1, 2)
        enviarVideo(preparado.galeriaId, "video.mp4", "0000ftypisom-video".bytes)

        when:
        def link = mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/publicar"))
                .andReturn()

        then:
        link.response.status == 200
    }

    def "video continua exposto e baixavel depois da selecao sem ter sido escolhido"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Video Fora Selecao")
        def videoId = enviarVideo(preparado.galeriaId, "video.mp4",
                "0000ftypisom-video".bytes)
        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())
        mockMvc.perform(post("/api/v1/public/galerias/${link.token}/selecao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        fotoIds : [preparado.midiaId],
                        videoIds: []])))
                .andExpect(status().isOk())

        when:
        def publico = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${link.token}"))
                .andExpect(status().isOk())
                .andReturn())
        def video = publico.midias.find { it.id == videoId }
        def download = mockMvc.perform(
                post("/api/v1/public/galerias/${link.token}/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([midiaId: videoId, versao: "auto"])))
                .andExpect(status().isOk())
                .andReturn()

        then:
        video != null
        video.disponivelParaDownload
        JsonCorpo.mapa(download).url != null
    }

    def "aceita video depois da entrega, expoe no link e invalida o zip"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Video Tardio")
        enviarVersaoEditada(preparado, Color.BLUE)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/entregar"))
                .andExpect(status().isOk())
        mockMvc.perform(get("/api/v1/public/galerias/${preparado.linkToken}/download-zip")
                .param("versao", "auto"))
                .andExpect(status().isOk())
        assert galeriaRepository.findById(preparado.galeriaId).get().zipConcluidoEm != null

        when:
        def videoId = enviarVideo(preparado.galeriaId, "video-tardio.mp4",
                "0000ftypisom-video-tardio".bytes)
        def publico = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${preparado.linkToken}"))
                .andExpect(status().isOk())
                .andReturn())
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())
        def armazenamento = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}/armazenamento"))
                .andExpect(status().isOk())
                .andReturn())
        def atualizada = galeriaRepository.findById(preparado.galeriaId).get()

        then:
        detalhe.galeria.status == "entregue"
        publico.midias.any { it.id == videoId && it.disponivelParaDownload }
        atualizada.zipBaixadoEm == null
        atualizada.zipConcluidoEm == null
        !armazenamento.elegivel
        armazenamento.motivoBloqueio.contains("ZIP")
    }

    def "bloqueia foto depois da entrega"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Foto Tardia")
        enviarVersaoEditada(preparado, Color.GREEN)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/entregar"))
                .andExpect(status().isOk())

        when:
        def resultado = mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/midias/upload")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        nomeArquivo   : "foto-tardia.jpg",
                        mimeType      : "image/jpeg",
                        tamanho       : 3,
                        checksumSha256: "a" * 64,
                        tipo          : "foto",
                        finalidade    : "edicao"])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "GALERIA_NAO_ACEITA_MIDIA"
    }

    def "remove video selecionado depois da entrega e invalida o zip"() {
        given:
        def preparado = prepararGaleriaComSelecao(
                "Cliente Substitui Video", false, true)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/selecao/reabrir"))
                .andExpect(status().isOk())
        mockMvc.perform(post("/api/v1/public/galerias/${preparado.linkToken}/selecao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        fotoIds : [preparado.midiaId],
                        videoIds: [preparado.videoId]])))
                .andExpect(status().isOk())
        enviarVersaoEditada(preparado, Color.RED)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/entregar"))
                .andExpect(status().isOk())
        mockMvc.perform(get("/api/v1/public/galerias/${preparado.linkToken}/download-zip")
                .param("versao", "auto"))
                .andExpect(status().isOk())
        assert galeriaRepository.findById(preparado.galeriaId).get().zipConcluidoEm != null

        when:
        mockMvc.perform(delete("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.videoId}"))
                .andExpect(status().isOk())
        def publico = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${preparado.linkToken}"))
                .andExpect(status().isOk())
                .andReturn())
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())
        def atualizada = galeriaRepository.findById(preparado.galeriaId).get()

        then:
        publico.midias.every { it.id != preparado.videoId }
        !detalhe.selecao.videoIds.contains(preparado.videoId)
        detalhe.selecao.videosSelecionados == 0
        atualizada.zipBaixadoEm == null
        atualizada.zipConcluidoEm == null
    }

    def "video baixa mesmo com extras pendentes, mas a foto continua bloqueada"() {
        given:
        def preparado = prepararGaleriaComSelecao(
                "Cliente Video Com Extras", true, true, true)

        when:
        def videoDownload = mockMvc.perform(
                post("/api/v1/public/galerias/${preparado.linkToken}/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                midiaId: preparado.videoId, versao: "auto"])))
                .andReturn()
        def fotoDownload = mockMvc.perform(
                post("/api/v1/public/galerias/${preparado.linkToken}/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                midiaId: preparado.midiaId, versao: "auto"])))
                .andReturn()

        then:
        videoDownload.response.status == 200
        fotoDownload.response.status == 422
        JsonCorpo.mapa(fotoDownload).codigo == "EXTRAS_PENDENTES"
    }

    def "video nao baixa quando a galeria esta cancelada"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Video Cancelado")
        def videoId = enviarVideo(preparado.galeriaId, "video.mp4",
                "0000ftypisom-video".bytes)
        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())
        def galeria = galeriaRepository.findById(preparado.galeriaId).get()
        galeria.cancelar()
        galeriaRepository.saveAndFlush(galeria)

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/public/galerias/${link.token}/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([midiaId: videoId, versao: "auto"])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "ENTREGA_INDISPONIVEL"
    }

    def "fluxo completo de galeria: upload, selecao e entrega"() {
        given:
        def cliente = Cenario.cliente(clienteRepository, "Marina Galeria")
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"), 1, 0)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.REALIZADO)
        agendamento.atualizarPagamentoEntrada(
                new BigDecimal("300.00"), new BigDecimal("30.00"),
                PagamentoEntrada.confirmada(new BigDecimal("300.00"), new BigDecimal("30.00"),
                        Instant.now(), "Teste"))
        agendamento.atualizarPagamentoFinal(
                PagamentoSaldo.recebido(new BigDecimal("700.00"), FormaPagamentoSaldo.PIX,
                        Instant.now(), "Teste"))
        agendamentoRepository.saveAndFlush(agendamento)

        def imagem = imagemJpeg()
        storage.simular(imagem.length, "image/jpeg", imagem)

        when:
        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())

        def sessao = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias/${galeria.id}/midias/upload")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        nomeArquivo   : "foto.jpg",
                        mimeType      : "image/jpeg",
                        tamanho       : imagem.length,
                        checksumSha256: sha256(imagem),
                        tipo          : "foto"
                ])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.estrategia').value("PUT"))
                .andReturn())

        def midia = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${galeria.id}/midias/upload/${sessao.arquivoId}/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([partes: [], tipo: "foto"])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.status').value("disponivel"))
                .andReturn())

        assert midiaRepository.countByGaleriaIdAndTipoAndStatus(
                galeria.id, MidiaTipo.FOTO, MidiaStatus.DISPONIVEL) == 1

        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${galeria.id}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        def publica = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${link.token}"))
                .andExpect(status().isOk())
                .andReturn())

        def selecao = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/public/galerias/${link.token}/selecao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([fotoIds: [midia.id], videoIds: []])))
                .andExpect(status().isOk())
                .andReturn())

        mockMvc.perform(post("/api/v1/galerias/${galeria.id}/edicao/iniciar"))
                .andExpect(status().isOk())
        mockMvc.perform(post("/api/v1/galerias/${galeria.id}/entrega/liberar-raw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([por: "Teste"])))
                .andExpect(status().isOk())
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${galeria.id}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        def download = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/public/galerias/${entrega.token}/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([midiaId: midia.id, versao: "original"])))
                .andExpect(status().isOk())
                .andReturn())

        then:
        galeria.status == "aguardando_upload"
        publica.midias.size() == 1
        publica.midias[0].id == midia.id
        publica.midias[0].thumbUrl != null
        selecao.protocolo.startsWith("SEL-")
        selecao.fotosExtras == 0
        entrega.token != null
        download.url.startsWith("http://fake-storage/")
    }

    def "inicia edicao automaticamente quando a selecao nao tem extras"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Edicao Automatica")

        when:
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        detalhe.galeria.status == "em_edicao"
    }

    def "mantem selecao enviada enquanto os extras estao pendentes"() {
        given:
        def preparado = prepararGaleriaComSelecao(
                "Cliente Extras Pendentes", true, false, true)

        when:
        def antes = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/extras/isentar"))
                .andExpect(status().isOk())
        def depois = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        antes.galeria.status == "selecao_enviada"
        depois.galeria.status == "em_edicao"
    }

    def "revoga entrega e volta para em edicao"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Revoga Entrega")
        enviarVersaoEditada(preparado)
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/revogar"))
                .andExpect(status().isOk())
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        entrega.token != null
        detalhe.galeria.status == "em_edicao"
    }

    def "envia versao editada de foto selecionada e entrega a versao final"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Versao Editada")
        def imagemEditada = imagemJpeg(160, 100, Color.RED)
        storage.simular(imagemEditada.length, "image/jpeg", imagemEditada)

        when:
        def sessao = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.midiaId}/editada/upload")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                nomeArquivo   : "foto-editada.jpg",
                                mimeType      : "image/jpeg",
                                tamanho       : imagemEditada.length,
                                checksumSha256: sha256(imagemEditada)
                        ])))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.estrategia').value("PUT"))
                .andReturn())

        def editada = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.midiaId}/editada/upload/${sessao.arquivoId}/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([partes: []])))
                .andExpect(status().isOk())
                .andReturn())

        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/edicao/iniciar"))
                .andExpect(status().isOk())
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        def download = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/public/galerias/${entrega.token}/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([midiaId: preparado.midiaId])))
                .andExpect(status().isOk())
                .andReturn())

        then:
        editada.editadaDisponivel
        editada.status == "disponivel"
        editada.editadaUrl != null
        editada.thumbUrl != null
        download.url.contains("/editadas/")
        download.nomeArquivo == "foto.jpg"
    }

    def "rejeita versao editada de midia nao selecionada"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Sem Selecao", true, false)
        def imagemEditada = imagemJpeg(140, 90, Color.GREEN)
        storage.simular(imagemEditada.length, "image/jpeg", imagemEditada)

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.extraMidiaId}/editada/upload")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                nomeArquivo   : "nao-selecionada.jpg",
                                mimeType      : "image/jpeg",
                                tamanho       : imagemEditada.length,
                                checksumSha256: sha256(imagemEditada)
                        ])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "MIDIA_NAO_SELECIONADA"
    }

    def "rejeita versao editada de video"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Video", false, true)

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.videoId}/editada/upload")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                nomeArquivo   : "video.mp4",
                                mimeType      : "image/jpeg",
                                tamanho       : 1024,
                                checksumSha256: "a" * 64
                        ])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "EDICAO_APENAS_FOTOS"
    }

    def "remove versao editada e volta a usar o original"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Remove Edicao")
        def imagemEditada = imagemJpeg(150, 95, Color.ORANGE)
        storage.simular(imagemEditada.length, "image/jpeg", imagemEditada)
        def sessao = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.midiaId}/editada/upload")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                nomeArquivo   : "editada.jpg",
                                mimeType      : "image/jpeg",
                                tamanho       : imagemEditada.length,
                                checksumSha256: sha256(imagemEditada)
                        ])))
                .andExpect(status().isOk())
                .andReturn())
        mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.midiaId}/editada/upload/${sessao.arquivoId}/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([partes: []])))
                .andExpect(status().isOk())

        when:
        mockMvc.perform(delete(
                "/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.midiaId}/editada"))
                .andExpect(status().isOk())

        def midia = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}/midias"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        !midia.itens[0].editadaDisponivel
        midia.itens[0].editadaUrl == null
    }

    def "nao publica entrega sem versao editada e sem raw liberado"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Sem Entrega")
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/edicao/iniciar"))
                .andExpect(status().isOk())

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "FOTOS_SEM_ENTREGA"
    }

    def "libera raw e entrega o arquivo original"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Raw")
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/edicao/iniciar"))
                .andExpect(status().isOk())

        when:
        def liberada = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/liberar-raw")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([por: "Ranny"])))
                .andExpect(status().isOk())
                .andReturn())
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())
        def download = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/public/galerias/${entrega.token}/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([midiaId: preparado.midiaId, versao: "original"])))
                .andExpect(status().isOk())
                .andReturn())

        then:
        liberada.rawLiberado
        liberada.rawLiberadoPor == "Ranny"
        download.url.contains("/midias/")
        !download.url.contains("/editadas/")
    }

    def "bloqueia download original quando raw nao foi liberado"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Raw Bloqueado")
        enviarVersaoEditada(preparado)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/edicao/iniciar"))
                .andExpect(status().isOk())
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/public/galerias/${entrega.token}/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([midiaId: preparado.midiaId, versao: "original"])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "RAW_NAO_LIBERADO"
    }

    def "nao revoga raw com foto selecionada sem edicao"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Raw Em Uso")
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/liberar-raw"))
                .andExpect(status().isOk())

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/revogar-raw"))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "RAW_EM_USO"
    }

    def "revoga raw quando todas as fotos tem versao editada"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Revoga Raw")
        enviarVersaoEditada(preparado, Color.CYAN)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/liberar-raw"))
                .andExpect(status().isOk())

        when:
        def resultado = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/revogar-raw"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        !resultado.rawLiberado
        resultado.rawLiberadoEm == null
        resultado.rawLiberadoPor == null
    }

    def "nao expoe original no payload publico sem liberar raw"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Payload Sem Raw")
        enviarVersaoEditada(preparado)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/edicao/iniciar"))
                .andExpect(status().isOk())
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def publica = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${entrega.token}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        publica.midias[0].originalUrl == null
        publica.midias[0].editadaUrl == null
        !publica.midias[0].previaMarcada
        !publica.midias[0].thumbUrl.contains('marca')
        publica.midias[0].thumbUrl.contains('/editadas/')
        publica.midias[0].thumbUrl.contains('op=preview')
        publica.midias[0].webUrl.contains('op=preview')
    }

    def "foto ainda em edicao mantem previa marcada no link publico"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Previa Marcada")
        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def publica = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${link.token}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        publica.midias[0].previaMarcada
        publica.midias[0].thumbUrl.contains("marca")
        publica.midias[0].webUrl.contains("marca")
    }

    def "foto pronta em selecao mantem previa marcada no link publico"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Pronta Em Selecao", "pronta")
        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def publica = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${link.token}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        publica.midias[0].finalidade == "pronta"
        !publica.midias[0].disponivelParaDownload
        publica.midias[0].previaMarcada
        publica.midias[0].thumbUrl.contains("marca")
        publica.midias[0].webUrl.contains("marca")
    }

    def "foto pronta na origem fica disponivel para download sem raw"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Foto Pronta", false, false,
                false, List.of(), 0, "pronta")

        when:
        def publica = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${preparado.linkToken}"))
                .andExpect(status().isOk())
                .andReturn())
        def download = mockMvc.perform(
                post("/api/v1/public/galerias/${preparado.linkToken}/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([midiaId: preparado.midiaId, versao: "auto"])))
                .andExpect(status().isOk())
                .andReturn()
        def zip = mockMvc.perform(
                get("/api/v1/public/galerias/${preparado.linkToken}/download-zip")
                        .param("versao", "auto"))
                .andExpect(status().isOk())
                .andReturn()

        then:
        publica.midias[0].finalidade == "pronta"
        publica.midias[0].disponivelParaDownload
        publica.midias[0].originalUrl == null
        publica.midias[0].editadaUrl == null
        !publica.midias[0].previaMarcada
        !publica.midias[0].thumbUrl.contains("marca")
        publica.midias[0].thumbUrl.contains("thumb-400.jpg")
        JsonCorpo.mapa(download).url != null
        zip.response.contentAsByteArray.length > 0
    }

    def "altera a finalidade da foto antes da selecao"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Finalidade")

        when:
        def alterada = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.midiaId}/finalidade")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([finalidade: "pronta"])))
                .andExpect(status().isOk())
                .andReturn())

        then:
        alterada.finalidade == "pronta"
        !alterada.editadaDisponivel
        !alterada.previaMarcada
        alterada.thumbUrl.contains("thumb-400.jpg")

        when:
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        detalhe.historico.any { it.tipo == "midia_finalidade_alterada" }
    }

    def "nao altera a finalidade depois de publicar a selecao"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Finalidade Bloqueada")

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.midiaId}/finalidade")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([finalidade: "pronta"])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "FINALIDADE_BLOQUEADA"
    }

    def "nao marca como pronta uma foto que ja tem versao editada"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Finalidade Editada")
        enviarVersaoEditada(preparado)

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.midiaId}/finalidade")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([finalidade: "pronta"])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "MIDIA_JA_EDITADA"
    }

    def "selecao mista com pronta conta extra e so libera apos pagamento"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Misto Extra")
        def prontaId = enviarFoto(preparado.galeriaId, "pronta-extra.jpg",
                imagemJpeg(150, 95, Color.GREEN), "pronta")
        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def selecao = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/public/galerias/${link.token}/selecao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                fotoIds : [preparado.midiaId, prontaId],
                                videoIds: []])))
                .andExpect(status().isOk())
                .andReturn())
        def antes = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${link.token}"))
                .andExpect(status().isOk())
                .andReturn())
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        selecao.fotosSelecionadas == 2
        selecao.fotosExtras == 1
        detalhe.galeria.fotosSelecionadas == 2
        detalhe.galeria.fotosProntas == 1
        detalhe.galeria.fotosLiberadas == 0
        antes.fase == "aguardando_pagamento"
        antes.midias.every { !it.disponivelParaDownload }
        def prontaAntes = antes.midias.find { it.id == prontaId }
        prontaAntes.previaMarcada
        prontaAntes.thumbUrl.contains("marca")
        prontaAntes.webUrl.contains("marca")

        when:
        pagarExtrasPendentes([galeriaId: preparado.galeriaId, linkToken: link.token])
        def depois = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${link.token}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        def prontaDepois = depois.midias.find { it.id == prontaId }
        prontaDepois.disponivelParaDownload
        !prontaDepois.previaMarcada
        !prontaDepois.thumbUrl.contains("marca")
        !depois.midias.find { it.id == preparado.midiaId }.disponivelParaDownload
    }

    def "entrega mista com pronta e edicao gera zip com as duas versoes"() {
        given:
        def preparado = criarGaleriaComFoto("Cliente Misto Zip", "edicao", 2)
        def prontaId = enviarFoto(preparado.galeriaId, "pronta-zip.jpg",
                imagemJpeg(150, 95, Color.GREEN), "pronta")
        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())
        mockMvc.perform(post("/api/v1/public/galerias/${link.token}/selecao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        fotoIds : [preparado.midiaId, prontaId],
                        videoIds: []])))
                .andExpect(status().isOk())
        enviarVersaoEditada(preparado, Color.CYAN)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/liberar-prontas"))
                .andExpect(status().isOk())
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/liberar-raw"))
                .andExpect(status().isOk())
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/revogar-raw"))
                .andExpect(status().isOk())

        when:
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())
        def zip = mockMvc.perform(
                get("/api/v1/public/galerias/${entrega.token}/download-zip")
                        .param("versao", "auto"))
                .andExpect(status().isOk())
                .andReturn()

        then:
        detalhe.galeria.status == "entregue"
        detalhe.galeria.fotosSelecionadas == 2
        detalhe.galeria.fotosProntas == 2
        detalhe.galeria.fotosLiberadas == 2
        zip.response.contentAsByteArray.length > 0
        contarEntradasZip(zip.response.contentAsByteArray) == 2
    }

    def "nao expoe original no payload publico mesmo apos liberar raw"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Payload Com Raw")
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/edicao/iniciar"))
                .andExpect(status().isOk())
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/liberar-raw"))
                .andExpect(status().isOk())
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def publica = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${entrega.token}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        publica.midias[0].originalUrl == null
        publica.midias[0].liberadaEm != null
        publica.midias[0].disponivelParaDownload
    }

    def "nao republica selecao depois do envio"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Republicar")

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/publicar"))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "SELECAO_NAO_PUBLICAVEL"
    }

    def "nao reabre selecao apos a entrega"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Reabrir Entrega")
        enviarVersaoEditada(preparado)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/edicao/iniciar"))
                .andExpect(status().isOk())
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/reabrir"))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "SELECAO_NAO_REABRIVEL"
    }

    def "zip registra downloads por arquivo"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente ZIP Registro")
        enviarVersaoEditada(preparado, Color.MAGENTA)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/edicao/iniciar"))
                .andExpect(status().isOk())
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/liberar-raw"))
                .andExpect(status().isOk())
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def validacao = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${entrega.token}/download-zip/validar")
                        .param("versao", "editada"))
                .andExpect(status().isOk())
                .andReturn())
        mockMvc.perform(get("/api/v1/public/galerias/${entrega.token}/download-zip")
                .param("versao", "editada"))
                .andExpect(status().isOk())

        then:
        validacao.quantidade == 1
        downloadRepository.count() == 1
    }

    def "filtra baixadas somente apos download do zip da entrega"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Filtro Baixadas")
        enviarVersaoEditada(preparado, Color.BLUE)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/edicao/iniciar"))
                .andExpect(status().isOk())
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def antes = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias")
                        .param("baixada", "true")
                        .param("q", "Cliente Filtro Baixadas"))
                .andExpect(status().isOk())
                .andReturn())
        mockMvc.perform(
                post("/api/v1/public/galerias/${entrega.token}/download")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                midiaId: preparado.midiaId, versao: "editada"])))
                .andExpect(status().isOk())
        def aposIndividual = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias")
                        .param("baixada", "true")
                        .param("q", "Cliente Filtro Baixadas"))
                .andExpect(status().isOk())
                .andReturn())
        def detalheIndividual = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())
        mockMvc.perform(get("/api/v1/public/galerias/${entrega.token}/download-zip")
                .param("versao", "editada"))
                .andExpect(status().isOk())
        def aposZip = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias")
                        .param("baixada", "true")
                        .param("q", "Cliente Filtro Baixadas"))
                .andExpect(status().isOk())
                .andReturn())
        def semZip = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias")
                        .param("baixada", "false")
                        .param("q", "Cliente Filtro Baixadas"))
                .andExpect(status().isOk())
                .andReturn())
        def detalheZip = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        antes.totalItens == 0
        aposIndividual.totalItens == 0
        detalheIndividual.galeria.zipBaixadoEm == null
        aposZip.totalItens == 1
        semZip.totalItens == 0
        detalheZip.galeria.zipBaixadoEm != null
    }

    def "lista galerias com nome e cor do pacote escolhido"() {
        given:
        def cliente = Cenario.cliente(clienteRepository, "Cliente Cor Pacote")
        def pacote = Cenario.pacote(pacoteRepository, "Pacote Colorido",
                new BigDecimal("1000.00"), 1, 0)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.RESERVADO)
        mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())

        when:
        def lista = JsonCorpo.mapa(mockMvc.perform(get("/api/v1/galerias"))
                .andExpect(status().isOk())
                .andReturn())
        def item = lista.itens.find { it.agendamentoId == agendamento.id }

        then:
        item.pacoteNome == "Pacote Colorido"
        item.pacoteCorHex == "#7C3AED"
    }

    def "numera fotos em sequencia e nao reutiliza numero apos remocao"() {
        given:
        def cliente = Cenario.cliente(clienteRepository, "Cliente Numeracao")
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"), 1, 0)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.REALIZADO)
        agendamento.atualizarPagamentoEntrada(
                new BigDecimal("300.00"), new BigDecimal("30.00"),
                PagamentoEntrada.confirmada(new BigDecimal("300.00"), new BigDecimal("30.00"),
                        Instant.now(), "Teste"))
        agendamento.atualizarPagamentoFinal(
                PagamentoSaldo.recebido(new BigDecimal("700.00"), FormaPagamentoSaldo.PIX,
                        Instant.now(), "Teste"))
        agendamentoRepository.saveAndFlush(agendamento)

        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())

        enviarFoto(galeria.id, "foto-1.jpg", imagemJpeg(120, 80, Color.BLUE))
        def segunda = enviarFoto(galeria.id, "foto-2.jpg", imagemJpeg(121, 80, Color.RED))
        enviarFoto(galeria.id, "foto-3.jpg", imagemJpeg(122, 80, Color.GREEN))

        when:
        mockMvc.perform(delete("/api/v1/galerias/${galeria.id}/midias/${segunda}"))
                .andExpect(status().isOk())
        def quarta = enviarFoto(galeria.id, "foto-4.jpg", imagemJpeg(123, 80, Color.ORANGE))
        def ativas = midiaRepository.findByGaleriaIdAndStatusNotOrderByOrdemAsc(
                galeria.id, MidiaStatus.REMOVIDA)

        then:
        ativas*.ordem == [1, 3, 4]
        ativas.find { it.id == quarta }.ordem == 4
    }

    def "remove um lote de fotos antes da selecao"() {
        given:
        def cliente = Cenario.cliente(clienteRepository, "Cliente Remocao Lote")
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"), 1, 0)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.REALIZADO)
        agendamento.atualizarPagamentoEntrada(
                new BigDecimal("300.00"), new BigDecimal("30.00"),
                PagamentoEntrada.confirmada(new BigDecimal("300.00"), new BigDecimal("30.00"),
                        Instant.now(), "Teste"))
        agendamento.atualizarPagamentoFinal(
                PagamentoSaldo.recebido(new BigDecimal("700.00"), FormaPagamentoSaldo.PIX,
                        Instant.now(), "Teste"))
        agendamentoRepository.saveAndFlush(agendamento)

        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())
        def primeira = enviarFoto(galeria.id, "foto-1.jpg", imagemJpeg(130, 80, Color.BLUE))
        def segunda = enviarFoto(galeria.id, "foto-2.jpg", imagemJpeg(131, 80, Color.RED))

        when:
        def resultado = mockMvc.perform(post("/api/v1/galerias/${galeria.id}/midias/remover")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([midiaIds: [primeira, segunda]])))
                .andExpect(status().isOk())
                .andReturn()

        then:
        def corpo = JsonCorpo.mapa(resultado)
        corpo.quantidadeRemovida == 2
        midiaRepository.findByGaleriaIdAndStatusNotOrderByOrdemAsc(
                galeria.id, MidiaStatus.REMOVIDA).isEmpty()
    }

    def "ordena a selecao publica pela numeracao da esquerda para a direita"() {
        given:
        def cliente = Cenario.cliente(clienteRepository, "Cliente Ordem Publica")
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"), 3, 0)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.REALIZADO)
        agendamento.atualizarPagamentoEntrada(
                new BigDecimal("300.00"), new BigDecimal("30.00"),
                PagamentoEntrada.confirmada(new BigDecimal("300.00"), new BigDecimal("30.00"),
                        Instant.now(), "Teste"))
        agendamento.atualizarPagamentoFinal(
                PagamentoSaldo.recebido(new BigDecimal("700.00"), FormaPagamentoSaldo.PIX,
                        Instant.now(), "Teste"))
        agendamentoRepository.saveAndFlush(agendamento)

        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())

        def primeira = enviarFoto(galeria.id, "foto-1.jpg", imagemJpeg(120, 80, Color.BLUE))
        def segunda = enviarFoto(galeria.id, "foto-2.jpg", imagemJpeg(121, 80, Color.RED))
        def terceira = enviarFoto(galeria.id, "foto-3.jpg", imagemJpeg(122, 80, Color.GREEN))

        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${galeria.id}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        mockMvc.perform(post("/api/v1/public/galerias/${link.token}/selecao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        fotoIds : [terceira, primeira, segunda],
                        videoIds: []
                ])))
                .andExpect(status().isOk())

        when:
        def publica = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${link.token}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        publica.midias.size() == 3
        publica.midias*.ordem == [1, 2, 3]
        publica.midias*.nomeOriginal == ["foto-1.jpg", "foto-2.jpg", "foto-3.jpg"]
    }

    def "prepara e baixa zip das fotos selecionadas para edicao"() {
        given:
        def preparado = prepararGaleriaComSelecao(
                "Cliente Download Selecao", true, false, true)

        when:
        def preparacao = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/download"))
                .andExpect(status().isOk())
                .andReturn())
        def zip = mockMvc.perform(get("/api/v1${preparacao.url}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("selecao.zip")))
                .andReturn()

        then:
        preparacao.quantidade == 2
        preparacao.expiraEm != null
        nomesZip(zip.response.contentAsByteArray) == ["001_foto.jpg", "002_extra.jpg"]
    }

    def "nao prepara download de selecao reaberta"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Download Reaberto")
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/selecao/reabrir"))
                .andExpect(status().isOk())

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/selecao/download"))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "SELECAO_NAO_ENVIADA"
    }

    def "nao baixa zip da selecao com token invalido"() {
        when:
        def resultado = mockMvc.perform(
                get("/api/v1/public/galerias/downloads/token-invalido/selecao.zip"))
                .andReturn()

        then:
        resultado.response.status == 404
    }

    def "cobra extras pela faixa alcancada e reflete no financeiro"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Faixas Progressivas", true, false, true,
                [FaixaFotoExtra.de(2, new BigDecimal("30.00"))], 2)

        when:
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())
        def financeiro = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/financeiro/mensal").param("mes", preparado.mes))
                .andExpect(status().isOk())
                .andReturn())

        then:
        detalhe.selecao.fotosExtras == 2
        detalhe.selecao.valorExtras == 60.0d
        detalhe.extras.valorUnitario == 50.0d
        detalhe.extras.valorMedioUnitario == 30.0d
        detalhe.extras.valorTotal == 60.0d
        detalhe.extras.detalhamento*.quantidade == [2]
        detalhe.extras.detalhamento*.valorUnitario == [30.0d]
        financeiro.totalExtras == 60.0d
        financeiro.totalExtrasPendentes == 60.0d
    }

    def "cobra tres extras pela faixa de dez reais"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Faixa Tres", true, false, true,
                [FaixaFotoExtra.de(3, new BigDecimal("10.00"))], 3, "edicao",
                new BigDecimal("15.00"))

        when:
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        detalhe.selecao.fotosExtras == 3
        detalhe.selecao.valorExtras == 30.0d
        detalhe.extras.valorTotal == 30.0d
        detalhe.extras.valorMedioUnitario == 10.0d
        detalhe.extras.detalhamento*.quantidade == [3]
        detalhe.extras.detalhamento*.valorUnitario == [10.0d]
    }

    def "dois extras antes da faixa continuam no valor base"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Antes Da Faixa", true, false, true,
                [FaixaFotoExtra.de(3, new BigDecimal("10.00"))], 2, "edicao",
                new BigDecimal("15.00"))

        when:
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        detalhe.selecao.fotosExtras == 2
        detalhe.selecao.valorExtras == 30.0d
        detalhe.extras.valorTotal == 30.0d
        detalhe.extras.detalhamento*.quantidade == [2]
        detalhe.extras.detalhamento*.valorUnitario == [15.0d]
    }

    def "delta zero ao atingir a faixa nao cria cobranca pendente"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente Delta Faixa", true, false, true,
                [FaixaFotoExtra.de(3, new BigDecimal("10.00"))], 2, "edicao",
                new BigDecimal("15.00"))
        pagarExtrasPendentes(preparado)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/selecao/reabrir"))
                .andExpect(status().isOk())
        def novoExtra = enviarFoto(preparado.galeriaId, "extra-faixa.jpg",
                imagemJpeg(130, 100, Color.MAGENTA))

        when:
        mockMvc.perform(post("/api/v1/public/galerias/${preparado.linkToken}/selecao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        fotoIds : [preparado.midiaId] + preparado.extrasIds + [novoExtra],
                        videoIds: []])))
                .andExpect(status().isOk())
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        detalhe.galeria.status == "em_edicao"
        detalhe.selecao.fotosExtras == 3
        detalhe.selecao.valorExtras == 30.0d
        detalhe.pedidosExtras.size() == 1
        detalhe.pedidosExtras[0].status == "pago"
        detalhe.resumoExtras.quantidadeTotal == 3
        detalhe.resumoExtras.valorTotal == 30.0d
        detalhe.resumoExtras.quantidadeCoberta == 2
        detalhe.resumoExtras.valorCoberto == 30.0d
        detalhe.resumoExtras.quantidadePendente == 0
        detalhe.resumoExtras.valorPendente == 0.0d
    }

    def "publica extras com chave pix e comprovante"() {
        given:
        Cenario.estudioComExtras(estudioRepository)
        def preparado = prepararGaleriaComSelecao("Cliente Extras Pix", true, false, true)

        def publica = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${preparado.linkToken}"))
                .andExpect(status().isOk())
                .andReturn())

        def comprovante = "%PDF-1.7\ncomprovante".getBytes("US-ASCII")
        storage.simular(comprovante.length, "application/pdf", comprovante)

        when:
        def sessao = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/public/galerias/${preparado.linkToken}/extras/comprovante/upload")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                nomeArquivo   : "comprovante.pdf",
                                mimeType      : "application/pdf",
                                tamanho       : comprovante.length,
                                checksumSha256: sha256(comprovante)
                        ])))
                .andExpect(status().isOk())
                .andReturn())
        def concluido = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/public/galerias/${preparado.linkToken}/extras/comprovante/upload/${sessao.arquivoId}/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([partes: []])))
                .andExpect(status().isOk())
                .andReturn())
        def confirmado = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/extras/confirmar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([formaPagamento: "pix", confirmadoPor: "Teste"])))
                .andExpect(status().isOk())
                .andReturn())
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        publica.extras.status == "pendente"
        publica.extras.chavePix == "pix-extras@teste.com"
        publica.extras.comprovanteNome == null
        concluido.comprovanteNome == "comprovante.pdf"
        concluido.comprovanteEnviadoEm != null
        confirmado.status == "pago"
        detalhe.extras.comprovanteUrl != null
    }

    def "nao confirma pix sem comprovante"() {
        given:
        Cenario.estudioComExtras(estudioRepository)
        def preparado = prepararGaleriaComSelecao(
                "Cliente Extras Sem Comprovante", true, false, true)

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/extras/confirmar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([formaPagamento: "pix", confirmadoPor: "Teste"])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "COMPROVANTE_OBRIGATORIO"
    }

    def "reabre com extras pagos e cobra apenas o delta"() {
        given:
        def preparado = prepararGaleriaComSelecao(
                "Cliente Extras Adicionais", true, false, true)
        pagarExtrasPendentes(preparado)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/selecao/reabrir"))
                .andExpect(status().isOk())
        def novoExtra = enviarFoto(preparado.galeriaId, "extra-novo.jpg",
                imagemJpeg(120, 100, Color.MAGENTA))

        when:
        mockMvc.perform(post("/api/v1/public/galerias/${preparado.linkToken}/selecao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        fotoIds : [preparado.midiaId, preparado.extraMidiaId, novoExtra],
                        videoIds: []])))
                .andExpect(status().isOk())
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())
        def financeiro = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/financeiro/mensal").param("mes", preparado.mes))
                .andExpect(status().isOk())
                .andReturn())

        then:
        detalhe.galeria.status == "selecao_enviada"
        detalhe.pedidosExtras.size() == 2
        detalhe.pedidosExtras[0].status == "pago"
        detalhe.pedidosExtras[0].quantidadeFotos == 1
        detalhe.pedidosExtras[1].status == "pendente"
        detalhe.pedidosExtras[1].quantidadeFotos == 1
        detalhe.pedidosExtras[1].valorTotal == 50.0d
        detalhe.resumoExtras.quantidadeCoberta == 1
        detalhe.resumoExtras.valorCoberto == 50.0d
        detalhe.resumoExtras.quantidadePendente == 1
        detalhe.resumoExtras.valorPendente == 50.0d
        financeiro.totalExtras == 100.0d
        financeiro.totalExtrasRecebidos == 50.0d
        financeiro.totalExtrasPendentes == 50.0d
    }

    def "reabre selecao sem extras em edicao e permite comprar extras"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente So Inclusas")
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/selecao/reabrir"))
                .andExpect(status().isOk())
        def novoExtra = enviarFoto(preparado.galeriaId, "extra-comprado.jpg",
                imagemJpeg(110, 100, Color.ORANGE))

        when:
        mockMvc.perform(post("/api/v1/public/galerias/${preparado.linkToken}/selecao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        fotoIds : [preparado.midiaId, novoExtra],
                        videoIds: []])))
                .andExpect(status().isOk())
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        detalhe.galeria.status == "selecao_enviada"
        detalhe.pedidosExtras.size() == 1
        detalhe.pedidosExtras[0].status == "pendente"
        detalhe.pedidosExtras[0].quantidadeFotos == 1
        detalhe.pedidosExtras[0].valorTotal == 50.0d
    }

    def "nao permite remover midia ja entregue ao reabrir"() {
        given:
        def preparado = prepararGaleriaComSelecao(
                "Cliente Midia Entregue", true, false, true)
        pagarExtrasPendentes(preparado)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/liberar-raw"))
                .andExpect(status().isOk())
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/revogar"))
                .andExpect(status().isOk())
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/selecao/reabrir"))
                .andExpect(status().isOk())

        when:
        def resultado = mockMvc.perform(
                post("/api/v1/public/galerias/${preparado.linkToken}/selecao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                fotoIds : [preparado.midiaId],
                                videoIds: []])))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "MIDIA_ENTREGUE_NAO_PODE_SER_REMOVIDA"
    }

    def "pre-edita antes da selecao e libera automaticamente com o flag ligado"() {
        given:
        def preparado = prepararGaleriaComEdicaoAntesDaSelecao(
                "Cliente Auto Liberacao", true)

        when:
        def publica = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${preparado.linkToken}"))
                .andExpect(status().isOk())
                .andReturn())
        def detalhe = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/galerias/${preparado.galeriaId}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        publica.fase == "em_liberacao"
        publica.midias.size() == 1
        publica.midias[0].liberacaoAutomatica
        publica.midias[0].disponivelParaDownload
        publica.midias[0].liberadaEm != null
        detalhe.links.find { it.tipo == "galeria" } != null
    }

    def "flag desligado mantem a midia pronta e exige liberacao manual"() {
        given:
        def preparado = prepararGaleriaComEdicaoAntesDaSelecao(
                "Cliente Liberacao Manual", false)

        when:
        def antes = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${preparado.linkToken}"))
                .andExpect(status().isOk())
                .andReturn())
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/liberar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([midiaIds: [preparado.midiaId]])))
                .andExpect(status().isOk())
        def depois = JsonCorpo.mapa(mockMvc.perform(
                get("/api/v1/public/galerias/${preparado.linkToken}"))
                .andExpect(status().isOk())
                .andReturn())

        then:
        !antes.midias[0].liberacaoAutomatica
        !antes.midias[0].disponivelParaDownload
        antes.midias[0].liberadaEm == null
        depois.midias[0].disponivelParaDownload
        depois.midias[0].liberadaEm != null
    }

    private Map prepararGaleriaComEdicaoAntesDaSelecao(String nomeCliente,
                                                       boolean autoLiberacao) {
        def cliente = Cenario.cliente(clienteRepository, nomeCliente)
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"), 1, 0,
                new BigDecimal("50.00"), null, List.of())
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.REALIZADO)
        agendamento.atualizarPagamentoEntrada(
                new BigDecimal("300.00"), new BigDecimal("30.00"),
                PagamentoEntrada.confirmada(new BigDecimal("300.00"), new BigDecimal("30.00"),
                        Instant.now(), "Teste"))
        agendamento.atualizarPagamentoFinal(
                PagamentoSaldo.recebido(new BigDecimal("700.00"), FormaPagamentoSaldo.PIX,
                        Instant.now(), "Teste"))
        agendamentoRepository.saveAndFlush(agendamento)

        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())

        def midiaId = enviarFoto(galeria.id, "foto.jpg", imagemJpeg())
        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${galeria.id}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())
        enviarVersaoEditada([galeriaId: galeria.id, midiaId: midiaId],
                Color.RED, autoLiberacao)
        mockMvc.perform(post("/api/v1/public/galerias/${link.token}/selecao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([fotoIds: [midiaId], videoIds: []])))
                .andExpect(status().isOk())

        return [galeriaId: galeria.id, midiaId: midiaId, linkToken: link.token]
    }

    private void pagarExtrasPendentes(Map preparado) {
        Cenario.estudioComExtras(estudioRepository)
        def comprovante = "%PDF-1.7\ncomprovante extras".getBytes("US-ASCII")
        storage.simular(comprovante.length, "application/pdf", comprovante)
        def sessao = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/public/galerias/${preparado.linkToken}/extras/comprovante/upload")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                nomeArquivo   : "comprovante.pdf",
                                mimeType      : "application/pdf",
                                tamanho       : comprovante.length,
                                checksumSha256: sha256(comprovante)
                        ])))
                .andExpect(status().isOk())
                .andReturn())
        mockMvc.perform(
                post("/api/v1/public/galerias/${preparado.linkToken}/extras/comprovante/upload/${sessao.arquivoId}/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([partes: []])))
                .andExpect(status().isOk())
        mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/extras/confirmar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                formaPagamento: "pix",
                                confirmadoPor : "Teste"])))
                .andExpect(status().isOk())
    }

    private Map criarGaleriaComFoto(String nomeCliente, String finalidade = "edicao",
                                    int fotosInclusas = 1, int videosInclusos = 0) {
        def cliente = Cenario.cliente(clienteRepository, nomeCliente)
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"),
                fotosInclusas, videosInclusos, new BigDecimal("50.00"), null, List.of())
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.REALIZADO)
        agendamento.atualizarPagamentoEntrada(
                new BigDecimal("300.00"), new BigDecimal("30.00"),
                PagamentoEntrada.confirmada(new BigDecimal("300.00"), new BigDecimal("30.00"),
                        Instant.now(), "Teste"))
        agendamento.atualizarPagamentoFinal(
                PagamentoSaldo.recebido(new BigDecimal("700.00"), FormaPagamentoSaldo.PIX,
                        Instant.now(), "Teste"))
        agendamentoRepository.saveAndFlush(agendamento)

        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())

        def midiaId = enviarFoto(galeria.id, "foto.jpg", imagemJpeg(), finalidade)
        return [galeriaId: galeria.id, midiaId: midiaId]
    }

    def "pacote misto exige as duas cotas e cobra excedente por categoria"() {
        given:
        def cliente = Cenario.cliente(clienteRepository, "Cliente Misto")
        def pacote = Cenario.pacoteMisto(pacoteRepository, "Misto", new BigDecimal("1000.00"),
                20, 10, 0, new BigDecimal("50.00"))
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.REALIZADO)
        agendamento.atualizarPagamentoEntrada(
                new BigDecimal("300.00"), new BigDecimal("30.00"),
                PagamentoEntrada.confirmada(new BigDecimal("300.00"), new BigDecimal("30.00"),
                        Instant.now(), "Teste"))
        agendamento.atualizarPagamentoFinal(
                PagamentoSaldo.recebido(new BigDecimal("700.00"), FormaPagamentoSaldo.PIX,
                        Instant.now(), "Teste"))
        agendamentoRepository.saveAndFlush(agendamento)

        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())

        def edicaoIds = (1..11).collect { index ->
            enviarFoto(galeria.id, "edicao-${index}.jpg",
                    imagemJpeg(100 + index, 80, new Color(20 * index % 255, 80, 120)),
                    "edicao")
        }
        def prontaIds = (1..10).collect { index ->
            enviarFoto(galeria.id, "pronta-${index}.jpg",
                    imagemJpeg(130 + index, 90, new Color(120, 20 * index % 255, 80)),
                    "pronta")
        }
        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${galeria.id}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when: "seleciona 9 para edicao e 10 prontas"
        def invalida = mockMvc.perform(post("/api/v1/public/galerias/${link.token}/selecao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([fotoIds: edicaoIds.take(9) + prontaIds, videoIds: []])))
                .andReturn()

        then:
        invalida.response.status == 422
        JsonCorpo.mapa(invalida).codigo == "FOTOS_SELECAO_INSUFICIENTES"

        when: "seleciona 11 para edicao e 10 prontas"
        def valida = mockMvc.perform(post("/api/v1/public/galerias/${link.token}/selecao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        fotoIds: edicaoIds + prontaIds,
                        videoIds: []
                ])))
                .andExpect(status().isOk())
                .andReturn()

        then:
        def selecao = JsonCorpo.mapa(valida)
        selecao.fotosEdicaoSelecionadas == 11
        selecao.fotosProntasSelecionadas == 10
        selecao.fotosExtras == 1
        selecao.fotosExtrasEdicao == 1
        selecao.fotosExtrasProntas == 0
        selecao.valorExtras == 50.0d
    }

    private Map prepararGaleriaComSelecao(String nomeCliente, boolean comExtra = false,
                                          boolean comVideo = false,
                                          boolean selecionarExtra = false,
                                          List<FaixaFotoExtra> faixas = List.of(),
                                          int quantidadeExtras = 0,
                                          String finalidade = "edicao",
                                          BigDecimal valorFotoExtra = new BigDecimal("50.00")) {
        def cliente = Cenario.cliente(clienteRepository, nomeCliente)
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"), 1,
                comVideo ? 1 : 0, valorFotoExtra, null, faixas)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.REALIZADO)
        agendamento.atualizarPagamentoEntrada(
                new BigDecimal("300.00"), new BigDecimal("30.00"),
                PagamentoEntrada.confirmada(new BigDecimal("300.00"), new BigDecimal("30.00"),
                        Instant.now(), "Teste"))
        agendamento.atualizarPagamentoFinal(
                PagamentoSaldo.recebido(new BigDecimal("700.00"), FormaPagamentoSaldo.PIX,
                        Instant.now(), "Teste"))
        agendamentoRepository.saveAndFlush(agendamento)

        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())

        def midiaId = enviarFoto(galeria.id, "foto.jpg", imagemJpeg(), finalidade)
        int totalExtras = quantidadeExtras > 0 ? quantidadeExtras : (comExtra ? 1 : 0)
        List<String> extrasIds = []
        for (int i = 0; i < totalExtras; i++) {
            String nomeExtra = i == 0 ? "extra.jpg" : "extra-${i + 1}.jpg"
            extrasIds << enviarFoto(galeria.id, nomeExtra,
                    imagemJpeg(100 + i, 100, new Color(10 + i * 30, 40, 60)))
        }
        String extraMidiaId = extrasIds.isEmpty() ? null : extrasIds[0]
        String videoId = null
        if (comVideo) {
            videoId = enviarVideo(galeria.id, "video.mp4", "0000ftypisom-video".bytes)
        }

        def link = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${galeria.id}/selecao/publicar"))
                .andExpect(status().isOk())
                .andReturn())
        def fotoIds = selecionarExtra && extraMidiaId != null
                ? [midiaId] + extrasIds : [midiaId]
        mockMvc.perform(post("/api/v1/public/galerias/${link.token}/selecao")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([fotoIds: fotoIds, videoIds: []])))
                .andExpect(status().isOk())

        return [galeriaId: galeria.id, midiaId: midiaId,
                extraMidiaId: extraMidiaId, extrasIds: extrasIds,
                videoId: videoId, linkToken: link.token,
                mes: java.time.YearMonth.from(agendamento.dataHoraInicio).toString()]
    }

    def "baixa zip com versoes editadas e originais"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente ZIP")
        enviarVersaoEditada(preparado, Color.PINK)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/edicao/iniciar"))
                .andExpect(status().isOk())
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/entrega/liberar-raw"))
                .andExpect(status().isOk())
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def zipEditado = mockMvc.perform(
                get("/api/v1/public/galerias/${entrega.token}/download-zip")
                        .param("versao", "editada"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("galeria.zip")))
                .andReturn()

        def zipOriginal = mockMvc.perform(
                get("/api/v1/public/galerias/${entrega.token}/download-zip")
                        .param("versao", "original"))
                .andExpect(status().isOk())
                .andReturn()

        then:
        def bytesEditado = zipEditado.response.contentAsByteArray
        bytesEditado.length > 0
        bytesEditado[0] == (byte) 0x50
        bytesEditado[1] == (byte) 0x4B
        zipOriginal.response.contentAsByteArray.length > 0
    }

    def "nao baixa zip original sem liberar raw"() {
        given:
        def preparado = prepararGaleriaComSelecao("Cliente ZIP Bloqueado")
        enviarVersaoEditada(preparado, Color.YELLOW)
        mockMvc.perform(post("/api/v1/galerias/${preparado.galeriaId}/edicao/iniciar"))
                .andExpect(status().isOk())
        def entrega = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/entrega/publicar"))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def resultado = mockMvc.perform(
                get("/api/v1/public/galerias/${entrega.token}/download-zip")
                        .param("versao", "original"))
                .andReturn()

        then:
        resultado.response.status == 422
        JsonCorpo.mapa(resultado).codigo == "RAW_NAO_LIBERADO"
    }

    private void enviarVersaoEditada(Map preparado, Color cor = Color.RED,
                                     boolean liberarAutomaticamente = true) {
        def imagem = imagemJpeg(150, 95, cor)
        storage.simular(imagem.length, "image/jpeg", imagem)
        def sessao = JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.midiaId}/editada/upload")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([
                                nomeArquivo          : "editada.jpg",
                                mimeType             : "image/jpeg",
                                tamanho              : imagem.length,
                                checksumSha256       : sha256(imagem),
                                liberarAutomaticamente: liberarAutomaticamente
                        ])))
                .andExpect(status().isOk())
                .andReturn())
        mockMvc.perform(
                post("/api/v1/galerias/${preparado.galeriaId}/midias/${preparado.midiaId}/editada/upload/${sessao.arquivoId}/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([partes: []])))
                .andExpect(status().isOk())
    }

    private String enviarFoto(String galeriaId, String nome, byte[] imagem,
                              String finalidade = "edicao") {
        storage.simular(imagem.length, "image/jpeg", imagem)
        def sessao = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias/${galeriaId}/midias/upload")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        nomeArquivo   : nome,
                        mimeType      : "image/jpeg",
                        tamanho       : imagem.length,
                        checksumSha256: sha256(imagem),
                        tipo          : "foto",
                        finalidade    : finalidade
                ])))
                .andExpect(status().isOk())
                .andReturn())
        return JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${galeriaId}/midias/upload/${sessao.arquivoId}/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([partes: [], tipo: "foto",
                                                 finalidade: finalidade])))
                .andExpect(status().isOk())
                .andReturn()).id
    }

    private String enviarVideo(String galeriaId, String nome, byte[] video) {
        storage.simular(video.length, "video/mp4", video)
        def sessao = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias/${galeriaId}/midias/upload")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([
                        nomeArquivo   : nome,
                        mimeType      : "video/mp4",
                        tamanho       : video.length,
                        checksumSha256: sha256(video),
                        tipo          : "video"
                ])))
                .andExpect(status().isOk())
                .andReturn())
        return JsonCorpo.mapa(mockMvc.perform(
                post("/api/v1/galerias/${galeriaId}/midias/upload/${sessao.arquivoId}/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonCorpo.json([partes: [], tipo: "video"])))
                .andExpect(status().isOk())
                .andReturn()).id
    }

    private static byte[] imagemJpeg() {
        return imagemJpeg(120, 80, Color.BLUE)
    }

    def "detalha a galeria pelo agendamento"() {
        given:
        def cliente = Cenario.cliente(clienteRepository, "Cliente Galeria Por Agendamento")
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"), 1, 0)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.RESERVADO)
        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())

        when:
        def resultado = mockMvc.perform(
                get("/api/v1/galerias/por-agendamento/${agendamento.id}"))
                .andExpect(status().isOk())
                .andReturn()

        then:
        JsonCorpo.mapa(resultado).galeria.id == galeria.id
        JsonCorpo.mapa(resultado).galeria.agendamentoId == agendamento.id
    }

    def "retorna 404 quando o agendamento nao tem galeria"() {
        given:
        def cliente = Cenario.cliente(clienteRepository, "Cliente Sem Galeria")
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"), 1, 0)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.RESERVADO)

        when:
        def resultado = mockMvc.perform(
                get("/api/v1/galerias/por-agendamento/${agendamento.id}"))
                .andReturn()

        then:
        resultado.response.status == 404
        JsonCorpo.mapa(resultado).codigo == "RECURSO_NAO_ENCONTRADO"
    }

    def "vincula a galeria criada ao agendamento"() {
        given:
        def cliente = Cenario.cliente(clienteRepository, "Cliente Vinculo Galeria")
        def pacote = Cenario.pacote(pacoteRepository, "Galeria", new BigDecimal("1000.00"), 1, 0)
        def agendamento = Cenario.agendamento(agendamentoRepository, cliente, pacote,
                Cenario.amanhaAsDez(), StatusAgendamento.RESERVADO)

        when:
        def galeria = JsonCorpo.mapa(mockMvc.perform(post("/api/v1/galerias")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonCorpo.json([agendamentoId: agendamento.id])))
                .andExpect(status().isOk())
                .andReturn())

        then:
        agendamentoRepository.findById(agendamento.id).get().galeriaId == galeria.id
    }

    private static byte[] imagemJpeg(int largura, int altura, Color cor) {
        def imagem = new BufferedImage(largura, altura, BufferedImage.TYPE_INT_RGB)
        def graphics = imagem.createGraphics()
        graphics.setColor(cor)
        graphics.fillRect(0, 0, imagem.width, imagem.height)
        graphics.dispose()
        def saida = new ByteArrayOutputStream()
        ImageIO.write(imagem, "jpg", saida)
        return saida.toByteArray()
    }

    private static int contarEntradasZip(byte[] conteudo) {
        int total = 0
        new ZipInputStream(new ByteArrayInputStream(conteudo)).withCloseable { zip ->
            while (zip.nextEntry != null) {
                total++
            }
        }
        return total
    }

    private static String sha256(byte[] conteudo) {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(conteudo))
    }

    private static List<String> nomesZip(byte[] conteudo) {
        def nomes = []
        new ZipInputStream(new ByteArrayInputStream(conteudo)).withCloseable { zip ->
            def entrada
            while ((entrada = zip.nextEntry) != null) {
                nomes << entrada.name
                zip.closeEntry()
            }
        }
        return nomes
    }
}
