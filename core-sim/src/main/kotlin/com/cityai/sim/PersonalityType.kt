package com.cityai.sim

import kotlinx.serialization.Serializable

@Serializable
enum class PersonalityType(val label: String, val role: String) {
    ENTREPRENEUR("Empreendedor", "Comércio e impostos altos"),
    WORKER("Operário", "Indústria, obras e greves"),
    ACADEMIC("Acadêmico", "Pesquisa e eficiência futura"),
    ECOLOGIST("Ecologista", "Saúde, parques e clima"),
    CONSERVATIVE("Conservador", "Estabilidade e baixa revolta"),
    HEDONIST("Hedonista", "Consumo, lazer e serviços"),
    REBEL("Rebelde", "Termômetro social e motins")
}
