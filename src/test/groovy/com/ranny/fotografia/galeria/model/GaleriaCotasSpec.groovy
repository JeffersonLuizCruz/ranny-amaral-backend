package com.ranny.fotografia.galeria.model

import spock.lang.Specification

class GaleriaCotasSpec extends Specification {

    def "galeria com fotos prontas nasce com a divisao por categoria ativa"() {
        when:
        def galeria = Galeria.criar("estudio", "agendamento", null, "cliente", "Cliente",
                20, 10, 0, BigDecimal.ZERO, List.of())

        then:
        galeria.fotosInclusas == 20
        galeria.fotosProntasInclusas == 10
        galeria.fotosSelecionaveis == 10
        galeria.cotasEntregaDefinidas
    }

    def "galeria sem fotos prontas mantem o comportamento legado de cota unica"() {
        when:
        def galeria = Galeria.criar("estudio", "agendamento", null, "cliente", "Cliente",
                20, 0, 0, BigDecimal.ZERO, List.of())

        then:
        !galeria.cotasEntregaDefinidas
        galeria.fotosSelecionaveis == 20
    }

    def "ajuste explicito ativa a divisao rigida mesmo com zero prontas"() {
        given:
        def galeria = Galeria.criar("estudio", "agendamento", null, "cliente", "Cliente",
                20, 0, 0, BigDecimal.ZERO, List.of())

        when:
        galeria.definirCotasEntrega(0)

        then:
        galeria.cotasEntregaDefinidas
        galeria.fotosProntasInclusas == 0
        galeria.fotosSelecionaveis == 20
    }

    def "rejeita cota de prontas acima do total"() {
        given:
        def galeria = Galeria.criar("estudio", "agendamento", null, "cliente", "Cliente",
                20, 10, 0, BigDecimal.ZERO, List.of())

        when:
        galeria.definirCotasEntrega(21)

        then:
        thrown(IllegalArgumentException)
    }
}
