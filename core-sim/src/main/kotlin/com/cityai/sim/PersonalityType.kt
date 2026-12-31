package com.cityai.sim

import kotlinx.serialization.Serializable

@Serializable
enum class PersonalityType(
    val label: String,
    val role: String,
    val colorHex: Long,
    val baseShare: Float
) {
    ENTREPRENEUR("Empreendedor", "Comércio e impostos", 0xFFF59E0B, 0.11f),
    WORKER("Operário", "Indústria e greves", 0xFF3B82F6, 0.28f),
    ACADEMIC("Acadêmico", "Pesquisa e eficiência", 0xFF8B5CF6, 0.10f),
    ECOLOGIST("Ecologista", "Saúde, parques e clima", 0xFF10B981, 0.11f),
    CONSERVATIVE("Conservador", "Estabilidade social", 0xFF94A3B8, 0.16f),
    HEDONIST("Hedonista", "Consumo e serviços", 0xFFEC4899, 0.14f),
    REBEL("Rebelde", "Termômetro de motins", 0xFFEF4444, 0.10f)
}
