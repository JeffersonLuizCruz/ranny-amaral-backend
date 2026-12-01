package com.ranny.fotografia.galeria.model;

import com.ranny.fotografia.shared.model.Auditoria;
import jakarta.persistence.Column;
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
import java.util.UUID;

/** Snapshot da selecao enviada pelo cliente. */
@Entity
@Table(name = "selecoes_galeria")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SelecaoGaleria {

    @Id
    @Column(length = 64)
    private String id;

    @Version
    @Column(name = "lock_version", nullable = false)
    private long lockVersion;

    @Column(name = "galeria_id", nullable = false, length = 64)
    private String galeriaId;

    @Column(nullable = false, unique = true, length = 30)
    private String protocolo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SelecaoStatus status;

    @Column(name = "fotos_selecionadas", nullable = false)
    private int fotosSelecionadas;

    @Column(name = "fotos_edicao_selecionadas", nullable = false)
    private int fotosEdicaoSelecionadas;

    @Column(name = "fotos_prontas_selecionadas", nullable = false)
    private int fotosProntasSelecionadas;

    @Column(name = "videos_selecionados", nullable = false)
    private int videosSelecionados;

    @Column(name = "fotos_extras", nullable = false)
    private int fotosExtras;

    @Column(name = "fotos_extras_edicao", nullable = false)
    private int fotosExtrasEdicao;

    @Column(name = "fotos_extras_prontas", nullable = false)
    private int fotosExtrasProntas;

    @Column(name = "valor_extras", nullable = false, precision = 10, scale = 2)
    private BigDecimal valorExtras;

    @Column(name = "enviada_em", nullable = false)
    private Instant enviadaEm;

    @Column(length = 45)
    private String ip;

    @Column(name = "user_agent", length = 300)
    private String userAgent;

    @Embedded
    private Auditoria auditoria;

    public static SelecaoGaleria criar(String galeriaId, String protocolo,
                                       int fotosSelecionadas, int videosSelecionados,
                                       int fotosExtras, BigDecimal valorExtras,
                                       String ip, String userAgent) {
        return criar(galeriaId, protocolo, fotosSelecionadas, fotosSelecionadas, 0,
                videosSelecionados, fotosExtras, fotosExtras, 0,
                valorExtras, ip, userAgent);
    }

    public static SelecaoGaleria criar(String galeriaId, String protocolo,
                                       int fotosSelecionadas, int fotosEdicaoSelecionadas,
                                       int fotosProntasSelecionadas, int videosSelecionados,
                                       int fotosExtras, int fotosExtrasEdicao,
                                       int fotosExtrasProntas, BigDecimal valorExtras,
                                       String ip, String userAgent) {
        SelecaoGaleria selecao = new SelecaoGaleria();
        selecao.id = UUID.randomUUID().toString();
        selecao.galeriaId = galeriaId;
        selecao.protocolo = protocolo;
        selecao.status = SelecaoStatus.ENVIADA;
        selecao.fotosSelecionadas = Math.max(0, fotosSelecionadas);
        selecao.fotosEdicaoSelecionadas = Math.max(0, fotosEdicaoSelecionadas);
        selecao.fotosProntasSelecionadas = Math.max(0, fotosProntasSelecionadas);
        selecao.videosSelecionados = Math.max(0, videosSelecionados);
        selecao.fotosExtras = Math.max(0, fotosExtras);
        selecao.fotosExtrasEdicao = Math.max(0, fotosExtrasEdicao);
        selecao.fotosExtrasProntas = Math.max(0, fotosExtrasProntas);
        selecao.valorExtras = valorExtras;
        selecao.enviadaEm = Instant.now();
        selecao.ip = ip;
        selecao.userAgent = userAgent;
        selecao.auditoria = Auditoria.iniciar();
        return selecao;
    }

    public void reabrir() {
        this.status = SelecaoStatus.REABERTA;
        this.auditoria.marcarAtualizacao();
    }

    /** Recalcula os contadores depois que uma midia removida sai do rascunho. */
    public void ajustarContagens(int fotosSelecionadas, int videosSelecionados) {
        ajustarContagens(fotosSelecionadas, fotosSelecionadas, 0, videosSelecionados,
                this.fotosExtras, this.fotosExtras, 0);
    }

    /** Recalcula os contadores por categoria e extras do rascunho reaberto. */
    public void ajustarContagens(int fotosSelecionadas, int fotosEdicaoSelecionadas,
                                 int fotosProntasSelecionadas, int videosSelecionados,
                                 int fotosExtras, int fotosExtrasEdicao,
                                 int fotosExtrasProntas) {
        this.fotosSelecionadas = Math.max(0, fotosSelecionadas);
        this.fotosEdicaoSelecionadas = Math.max(0, fotosEdicaoSelecionadas);
        this.fotosProntasSelecionadas = Math.max(0, fotosProntasSelecionadas);
        this.videosSelecionados = Math.max(0, videosSelecionados);
        this.fotosExtras = Math.max(0, fotosExtras);
        this.fotosExtrasEdicao = Math.max(0, fotosExtrasEdicao);
        this.fotosExtrasProntas = Math.max(0, fotosExtrasProntas);
        this.auditoria.marcarAtualizacao();
    }
}
