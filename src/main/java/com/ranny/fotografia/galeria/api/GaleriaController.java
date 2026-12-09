package com.ranny.fotografia.galeria.api;

import com.ranny.fotografia.galeria.service.GaleriaService;
import com.ranny.fotografia.shared.api.PaginaResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Rotas administrativas de galerias. */
@RestController
@RequestMapping("/api/v1/galerias")
@Tag(name = "Galerias", description = "Galerias, midias, selecao, extras e entrega")
public class GaleriaController {

    private final GaleriaService galeriaService;

    public GaleriaController(GaleriaService galeriaService) {
        this.galeriaService = galeriaService;
    }

    @PostMapping
    @Operation(summary = "Cria ou retorna a galeria de um ensaio")
    public GaleriaDtos.GaleriaResponse criar(@Valid @RequestBody GaleriaDtos.CriarGaleriaRequest request) {
        return galeriaService.criar(request);
    }

    @GetMapping
    @Operation(summary = "Lista galerias de forma paginada")
    public PaginaResponse<GaleriaDtos.GaleriaResponse> listar(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Boolean baixada,
            @RequestParam(required = false) Integer pagina,
            @RequestParam(required = false) Integer tamanho) {
        return galeriaService.listar(status, q, baixada, pagina, tamanho);
    }

    @GetMapping("/por-agendamento/{agendamentoId}")
    @Operation(summary = "Detalha a galeria de um ensaio")
    public GaleriaDtos.GaleriaDetalheResponse detalharPorAgendamento(
            @PathVariable String agendamentoId) {
        return galeriaService.detalharPorAgendamento(agendamentoId);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Detalha uma galeria")
    public GaleriaDtos.GaleriaDetalheResponse detalhar(@PathVariable String id) {
        return galeriaService.detalhar(id);
    }

    @GetMapping("/{id}/midias")
    @Operation(summary = "Lista as midias da galeria")
    public PaginaResponse<GaleriaDtos.MidiaResponse> listarMidias(
            @PathVariable String id,
            @RequestParam(required = false) Integer pagina,
            @RequestParam(required = false) Integer tamanho) {
        return galeriaService.listarMidias(id, pagina, tamanho);
    }

    @PostMapping("/{id}/midias/upload")
    @Operation(summary = "Inicia o upload direto de uma midia")
    public GaleriaDtos.UploadSessaoResponse iniciarUpload(
            @PathVariable String id,
            @Valid @RequestBody GaleriaDtos.IniciarMidiaUploadRequest request) {
        return galeriaService.iniciarUpload(id, request);
    }

    @PostMapping("/{id}/midias/upload/{arquivoId}/complete")
    @Operation(summary = "Conclui o upload, processa derivados e cria a midia")
    public GaleriaDtos.MidiaResponse concluirUpload(
            @PathVariable String id,
            @PathVariable String arquivoId,
            @Valid @RequestBody GaleriaDtos.ConcluirMidiaUploadRequest request) {
        return galeriaService.concluirUpload(id, arquivoId, request);
    }

    @PostMapping("/{id}/midias/upload/{arquivoId}/abort")
    @Operation(summary = "Aborta um upload de midia")
    public void abortarUpload(@PathVariable String id, @PathVariable String arquivoId,
                              @RequestParam String tipo) {
        galeriaService.abortarUpload(id, arquivoId, tipo);
    }

    @DeleteMapping("/{id}/midias/{midiaId}")
    @Operation(summary = "Remove uma midia da galeria")
    public void removerMidia(@PathVariable String id, @PathVariable String midiaId) {
        galeriaService.removerMidia(id, midiaId);
    }

    @PostMapping("/{id}/midias/remover")
    @Operation(summary = "Remove um lote de fotos antes da selecao")
    public GaleriaDtos.RemoverMidiasResponse removerMidias(
            @PathVariable String id,
            @Valid @RequestBody GaleriaDtos.RemoverMidiasRequest request) {
        return galeriaService.removerFotos(id, request.midiaIds());
    }

    @PostMapping("/{id}/midias/{midiaId}/reprocessar")
    @Operation(summary = "Reprocessa os derivados de uma foto")
    public GaleriaDtos.MidiaResponse reprocessarMidia(
            @PathVariable String id, @PathVariable String midiaId) {
        return galeriaService.reprocessarMidia(id, midiaId);
    }

    @PostMapping("/{id}/midias/reprocessar-pendentes")
    @Operation(summary = "Reprocessa fotos presas ou com falha de processamento")
    public GaleriaDtos.ReprocessarPendentesResponse reprocessarPendentes(
            @PathVariable String id) {
        return galeriaService.reprocessarPendentes(id);
    }

    @PostMapping("/{id}/midias/{midiaId}/editada/upload")
    @Operation(summary = "Inicia o upload da versao final editada de uma foto")
    public GaleriaDtos.UploadSessaoResponse iniciarUploadEditada(
            @PathVariable String id,
            @PathVariable String midiaId,
            @Valid @RequestBody GaleriaDtos.IniciarMidiaEditadaUploadRequest request) {
        return galeriaService.iniciarUploadEditada(id, midiaId, request);
    }

    @PostMapping("/{id}/midias/{midiaId}/editada/upload/{arquivoId}/complete")
    @Operation(summary = "Conclui o upload da versao editada e gera os derivados")
    public GaleriaDtos.MidiaResponse concluirUploadEditada(
            @PathVariable String id,
            @PathVariable String midiaId,
            @PathVariable String arquivoId,
            @Valid @RequestBody GaleriaDtos.ConcluirMidiaEditadaUploadRequest request) {
        return galeriaService.concluirUploadEditada(id, midiaId, arquivoId, request);
    }

    @PostMapping("/{id}/midias/{midiaId}/editada/upload/{arquivoId}/abort")
    @Operation(summary = "Aborta o upload da versao editada")
    public void abortarUploadEditada(@PathVariable String id, @PathVariable String midiaId,
                                     @PathVariable String arquivoId) {
        galeriaService.abortarUploadEditada(id, midiaId, arquivoId);
    }

    @PostMapping("/{id}/midias/{midiaId}/auto-liberacao")
    @Operation(summary = "Liga ou desliga a liberacao automatica de uma midia")
    public GaleriaDtos.MidiaResponse definirAutoLiberacao(
            @PathVariable String id,
            @PathVariable String midiaId,
            @Valid @RequestBody GaleriaDtos.AutoLiberacaoRequest request) {
        return galeriaService.definirAutoLiberacao(id, midiaId,
                request.liberarAutomaticamente());
    }

    @PostMapping("/{id}/midias/{midiaId}/finalidade")
    @Operation(summary = "Corrige a finalidade de uma foto antes da selecao")
    public GaleriaDtos.MidiaResponse alterarFinalidade(
            @PathVariable String id,
            @PathVariable String midiaId,
            @Valid @RequestBody GaleriaDtos.AlterarFinalidadeRequest request) {
        return galeriaService.alterarFinalidade(id, midiaId, request.finalidade());
    }

    @PutMapping("/{id}/cotas-entrega")
    @Operation(summary = "Ajusta as cotas de fotos do pacote misto")
    public GaleriaDtos.GaleriaResponse ajustarCotas(
            @PathVariable String id,
            @Valid @RequestBody GaleriaDtos.CotasEntregaRequest request) {
        return galeriaService.ajustarCotas(id, request.fotosProntasInclusas());
    }

    @DeleteMapping("/{id}/midias/{midiaId}/editada")
    @Operation(summary = "Remove a versao editada vinculada a uma foto")
    public void removerVersaoEditada(@PathVariable String id, @PathVariable String midiaId) {
        galeriaService.removerVersaoEditada(id, midiaId);
    }

    @PostMapping("/{id}/selecao/publicar")
    @Operation(summary = "Publica ou renova o link de selecao")
    public GaleriaDtos.LinkResponse publicarSelecao(@PathVariable String id) {
        return galeriaService.publicarSelecao(id);
    }

    @PostMapping("/{id}/selecao/reabrir")
    @Operation(summary = "Reabre a selecao existente")
    public GaleriaDtos.LinkResponse reabrirSelecao(@PathVariable String id) {
        return galeriaService.reabrirSelecao(id);
    }

    @PostMapping("/{id}/selecao/download")
    @Operation(summary = "Prepara o download das fotos selecionadas para edicao")
    public GaleriaDtos.DownloadSelecaoResponse prepararDownloadSelecao(
            @PathVariable String id) {
        return galeriaService.prepararDownloadSelecao(id);
    }

    @PostMapping("/{id}/extras/confirmar")
    @Operation(summary = "Confirma o pagamento dos extras")
    public GaleriaDtos.PedidoExtrasResponse confirmarExtras(
            @PathVariable String id,
            @Valid @RequestBody GaleriaDtos.ExtrasConfirmacaoRequest request) {
        return galeriaService.confirmarExtras(id, request);
    }

    @PostMapping("/{id}/extras/isentar")
    @Operation(summary = "Isenta os extras")
    public GaleriaDtos.PedidoExtrasResponse isentarExtras(
            @PathVariable String id, @RequestParam(required = false) String por) {
        return galeriaService.isentarExtras(id, por);
    }

    @PostMapping("/{id}/edicao/iniciar")
    @Operation(summary = "Inicia a edicao")
    public void iniciarEdicao(@PathVariable String id) {
        galeriaService.iniciarEdicao(id);
    }

    @PostMapping("/{id}/edicao/liberar")
    @Operation(summary = "Libera a edicao manualmente com motivo")
    public GaleriaDtos.PedidoExtrasResponse liberarEdicao(
            @PathVariable String id,
            @Valid @RequestBody GaleriaDtos.LiberacaoEdicaoRequest request) {
        return galeriaService.liberarEdicaoManual(id, request);
    }

    @PostMapping("/{id}/entrega/liberar")
    @Operation(summary = "Libera um lote de midias prontas para download")
    public GaleriaDtos.LiberarLoteResponse liberarLote(
            @PathVariable String id,
            @Valid @RequestBody GaleriaDtos.LiberarLoteRequest request) {
        return galeriaService.liberarLote(id, request.midiaIds());
    }

    @PostMapping("/{id}/entrega/liberar-prontas")
    @Operation(summary = "Libera todas as midias selecionadas que ja estao prontas")
    public GaleriaDtos.LiberarLoteResponse liberarProntas(@PathVariable String id) {
        return galeriaService.liberarProntas(id);
    }

    @PostMapping("/{id}/entrega/revogar-liberacao")
    @Operation(summary = "Revoga a liberacao de um lote de midias")
    public GaleriaDtos.LiberarLoteResponse revogarLiberacao(
            @PathVariable String id,
            @Valid @RequestBody GaleriaDtos.LiberarLoteRequest request) {
        return galeriaService.revogarLiberacao(id, request.midiaIds());
    }

    @PostMapping("/{id}/entrega/publicar")
    @Operation(summary = "Finaliza a entrega e renova o link do cliente")
    public GaleriaDtos.LinkResponse publicarEntrega(@PathVariable String id) {
        return galeriaService.publicarEntrega(id);
    }

    @PostMapping("/{id}/entrega/entregar")
    @Operation(summary = "Libera as midias prontas e publica a entrega em uma unica acao")
    public GaleriaDtos.EntregaResponse entregarAoCliente(@PathVariable String id) {
        return galeriaService.entregarAoCliente(id);
    }

    @PostMapping("/{id}/entrega/revogar")
    @Operation(summary = "Revoga a entrega e suspende os downloads")
    public void revogarEntrega(@PathVariable String id) {
        galeriaService.revogarEntrega(id);
    }

    @PostMapping("/{id}/link/renovar")
    @Operation(summary = "Renova o link unico do cliente")
    public GaleriaDtos.LinkResponse renovarLink(@PathVariable String id) {
        return galeriaService.renovarLink(id);
    }

    /**
     * @deprecated RAW não é mais exposto na UI; endpoint mantido para
     * compatibilidade, automação e QA.
     */
    @Deprecated(since = "2026-11", forRemoval = false)
    @PostMapping("/{id}/entrega/liberar-raw")
    @Operation(summary = "Libera os arquivos originais para download (depreciado)")
    public GaleriaDtos.GaleriaResponse liberarRaw(
            @PathVariable String id,
            @RequestBody(required = false) GaleriaDtos.LiberacaoRawRequest request) {
        return galeriaService.liberarRaw(id, request == null ? null : request.por());
    }

    /**
     * @deprecated RAW não é mais exposto na UI; endpoint mantido para
     * compatibilidade, automação e QA.
     */
    @Deprecated(since = "2026-11", forRemoval = false)
    @PostMapping("/{id}/entrega/revogar-raw")
    @Operation(summary = "Revoga a liberacao dos arquivos originais (depreciado)")
    public GaleriaDtos.GaleriaResponse revogarRaw(@PathVariable String id) {
        return galeriaService.revogarRaw(id);
    }
}
