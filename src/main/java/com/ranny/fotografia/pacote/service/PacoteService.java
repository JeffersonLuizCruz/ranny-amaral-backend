package com.ranny.fotografia.pacote.service;

import com.ranny.fotografia.pacote.PacoteConsulta;
import com.ranny.fotografia.pacote.PacoteResumo;
import com.ranny.fotografia.pacote.api.PacoteRequest;
import com.ranny.fotografia.pacote.api.PacoteResponse;
import com.ranny.fotografia.pacote.model.FaixaFotoExtra;
import com.ranny.fotografia.pacote.model.Pacote;
import com.ranny.fotografia.pacote.model.PromocaoPacote;
import com.ranny.fotografia.pacote.repository.PacoteRepository;
import com.ranny.fotografia.shared.api.PaginaResponse;
import com.ranny.fotografia.shared.api.Paginacao;
import com.ranny.fotografia.shared.exception.ConflitoException;
import com.ranny.fotografia.shared.exception.RequisicaoInvalidaException;
import com.ranny.fotografia.shared.exception.RecursoNaoEncontradoException;
import com.ranny.fotografia.shared.ports.VerificadorVinculoPacote;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PATTERN: Facade + Strategy + Specification (regra de inferencia).
 *
 * <p>A inferencia de quantidades usa a mesma heuristica do frontend ("20 fotos",
 * "1 video") para pacotes legados que nao informam os campos. Ela fica isolada
 * em metodos privados, e o service atua como facade: normaliza o request,
 * aplica defaults, persiste e converte para DTO.
 *
 * <p>A exclusao usa as estrategias de {@link VerificadorVinculoPacote} para
 * bloquear pacotes usados por agendamentos sem depender do modulo agenda.
 */
@Service
public class PacoteService implements PacoteConsulta {

    private static final Pattern PADRAO_FOTOS = Pattern.compile("(\\d+)\\s*fotos?", Pattern.CASE_INSENSITIVE);
    private static final Pattern PADRAO_VIDEOS = Pattern.compile("(\\d+)\\s*v[ií]deos?", Pattern.CASE_INSENSITIVE);

    private final PacoteRepository pacoteRepository;
    private final List<VerificadorVinculoPacote> verificadoresDeVinculo;

    public PacoteService(PacoteRepository pacoteRepository,
                         List<VerificadorVinculoPacote> verificadoresDeVinculo) {
        this.pacoteRepository = pacoteRepository;
        this.verificadoresDeVinculo = List.copyOf(verificadoresDeVinculo);
    }

    @Transactional(readOnly = true)
    public PaginaResponse<PacoteResponse> listar(Boolean ativo, String busca,
                                                 Integer pagina, Integer tamanho) {
        var pageable = Paginacao.de(pagina, tamanho, Sort.by(Sort.Direction.ASC, "nome"));
        String termo = busca == null || busca.isBlank()
                ? "%"
                : "%" + busca.trim().toLowerCase(Locale.ROOT) + "%";
        Page<Pacote> pacotes = pacoteRepository.buscar(termo, ativo, pageable);
        return PaginaResponse.de(pacotes, PacoteResponse::de);
    }

    @Transactional(readOnly = true)
    public PacoteResponse buscarPorId(String id) {
        return PacoteResponse.de(obter(id));
    }

    @Transactional
    public PacoteResponse criar(PacoteRequest request) {
        List<String> itens = normalizarItens(request.itensInclusos());
        int fotos = resolverQuantidade(request.quantidadeFotosInclusas(), itens, PADRAO_FOTOS);
        int fotosProntas = resolverFotosProntas(request.quantidadeFotosProntasInclusas(), fotos);
        Pacote pacote = Pacote.criar(
                request.nome().trim(),
                request.duracaoMinutos(),
                request.valor(),
                normalizarDescricao(request.descricao()),
                request.corHex().trim(),
                itens,
                request.ativo() == null || request.ativo(),
                fotos,
                resolverQuantidade(request.quantidadeVideosInclusos(), itens, PADRAO_VIDEOS),
                resolverValorFotoExtra(request.valorFotoExtra()),
                fotosProntas,
                montarFaixas(request.faixasFotoExtra()),
                montarPromocao(request.promocao()));
        return PacoteResponse.de(pacoteRepository.save(pacote));
    }

    @Transactional
    public PacoteResponse atualizar(String id, PacoteRequest request) {
        Pacote pacote = obter(id);
        List<String> itens = normalizarItens(request.itensInclusos());
        int fotos = resolverQuantidade(request.quantidadeFotosInclusas(), itens, PADRAO_FOTOS);
        int fotosProntas = resolverFotosProntas(request.quantidadeFotosProntasInclusas(), fotos);
        pacote.atualizar(
                request.nome().trim(),
                request.duracaoMinutos(),
                request.valor(),
                normalizarDescricao(request.descricao()),
                request.corHex().trim(),
                itens,
                request.ativo() != null && request.ativo(),
                fotos,
                resolverQuantidade(request.quantidadeVideosInclusos(), itens, PADRAO_VIDEOS),
                resolverValorFotoExtra(request.valorFotoExtra()),
                fotosProntas,
                montarFaixas(request.faixasFotoExtra()),
                montarPromocao(request.promocao()));
        return PacoteResponse.de(pacote);
    }

    @Transactional
    public PacoteResponse alternarAtivo(String id) {
        Pacote pacote = obter(id);
        pacote.alternarAtivo();
        return PacoteResponse.de(pacote);
    }

    @Transactional
    public void excluir(String id) {
        Pacote pacote = obter(id);
        boolean possuiVinculo = verificadoresDeVinculo.stream()
                .anyMatch(verificador -> verificador.possuiVinculo(id));
        if (possuiVinculo) {
            throw new ConflitoException("PACOTE_COM_VINCULO",
                    "O pacote '%s' possui agendamentos vinculados e nao pode ser excluido.".formatted(pacote.getNome()));
        }
        pacoteRepository.delete(pacote);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PacoteResumo> buscar(String pacoteId) {
        if (pacoteId == null || pacoteId.isBlank()) {
            return Optional.empty();
        }
        return pacoteRepository.findById(pacoteId).map(PacoteService::paraResumo);
    }

    private Pacote obter(String id) {
        return pacoteRepository.findById(id)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Pacote", id));
    }

    private static int resolverQuantidade(Integer informada, List<String> itens, Pattern padrao) {
        if (informada != null) {
            return Math.max(0, informada);
        }
        String texto = String.join(" ", itens);
        Matcher matcher = padrao.matcher(texto);
        if (matcher.find()) {
            try {
                return Math.max(0, Integer.parseInt(matcher.group(1)));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    private static int resolverFotosProntas(Integer informada, int fotosInclusas) {
        int prontas = informada == null ? 0 : Math.max(0, informada);
        if (prontas > fotosInclusas) {
            throw new RequisicaoInvalidaException("FOTOS_PRONTAS_INVALIDAS",
                    "As fotos ja editadas inclusas nao podem exceder o total de fotos inclusas.");
        }
        return prontas;
    }

    private static BigDecimal resolverValorFotoExtra(BigDecimal valor) {
        return valor == null ? BigDecimal.ZERO : valor;
    }

    private static String normalizarDescricao(String descricao) {
        return descricao == null || descricao.isBlank() ? "" : descricao.trim();
    }

    private static List<String> normalizarItens(List<String> itens) {
        if (itens == null) {
            return List.of();
        }
        return itens.stream()
                .filter(item -> item != null && !item.isBlank())
                .map(String::trim)
                .toList();
    }

    private static List<FaixaFotoExtra> montarFaixas(
            List<PacoteRequest.FaixaFotoExtraRequest> faixas) {
        if (faixas == null || faixas.isEmpty()) {
            return List.of();
        }
        List<FaixaFotoExtra> ordenadas = faixas.stream()
                .filter(Objects::nonNull)
                .map(faixa -> FaixaFotoExtra.de(
                        faixa.quantidadeMinima(), faixa.valorUnitario()))
                .sorted(Comparator.comparingInt(FaixaFotoExtra::getQuantidadeMinima))
                .toList();
        Set<Integer> minimos = new HashSet<>();
        for (FaixaFotoExtra faixa : ordenadas) {
            if (faixa.getQuantidadeMinima() < 2) {
                throw new RequisicaoInvalidaException("FAIXA_FOTO_EXTRA_INVALIDA",
                        "A primeira faixa deve comecar na 2a foto extra.");
            }
            if (!minimos.add(faixa.getQuantidadeMinima())) {
                throw new RequisicaoInvalidaException("FAIXA_FOTO_EXTRA_INVALIDA",
                        "Nao repita a mesma quantidade minima nas faixas de foto extra.");
            }
        }
        return ordenadas;
    }

    private static PromocaoPacote montarPromocao(PacoteRequest.PromocaoRequest promocao) {
        if (promocao == null) {
            return null;
        }
        return PromocaoPacote.de(
                promocao.ativa(),
                promocao.valorPromocional(),
                promocao.validaAte(),
                promocao.rotulo());
    }

    private static PacoteResumo paraResumo(Pacote pacote) {
        PacoteResumo.PromocaoResumo promocao = pacote.getPromocao() == null ? null
                : new PacoteResumo.PromocaoResumo(
                        pacote.getPromocao().estaAtiva(),
                        pacote.getPromocao().getValorPromocional(),
                        pacote.getPromocao().getValidaAte(),
                        pacote.getPromocao().getRotulo());
        return new PacoteResumo(
                pacote.getId(),
                pacote.getNome(),
                pacote.getCorHex(),
                pacote.getDuracaoMinutos(),
                pacote.getValor(),
                pacote.getItensInclusos(),
                pacote.getQuantidadeFotosInclusas(),
                pacote.getQuantidadeFotosProntasInclusas(),
                pacote.getQuantidadeVideosInclusos(),
                pacote.getValorFotoExtra(),
                pacote.faixasFotoExtraSnapshot(),
                promocao,
                pacote.isAtivo());
    }
}
