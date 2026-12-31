package com.cityai.sim

import kotlinx.serialization.Serializable

enum class CityAction(
    val label: String,
    val shortLabel: String,
    val cost: Double,
    val icon: String
) {
    HOLD("Manter / Poupar", "Poupar", 0.0, "⏳"),
    BUILD_RESIDENTIAL("Construir Moradia", "Moradia", 200.0, "🏠"),
    BUILD_COMMERCIAL("Construir Comércio", "Comércio", 260.0, "🏬"),
    BUILD_INDUSTRIAL("Construir Indústria", "Indústria", 300.0, "🏭"),
    BUILD_CLEAN_POWER("Energia Limpa", "E.Limpa", 340.0, "☀️"),
    BUILD_FOSSIL_POWER("Usina Fóssil", "E.Fóssil", 170.0, "⛽"),
    BUILD_HEALTH_EDU("Saúde / Escola", "Saúde", 310.0, "🏥"),
    BUILD_SECURITY("Segurança / Bombeiros", "Segurança", 230.0, "🛡️"),
    BUILD_PARK("Parque / Lazer", "Parque", 140.0, "🌳"),
    TAX_UP("Subir Imposto (+2%)", "Imp +2%", 0.0, "📈"),
    TAX_DOWN("Baixar Imposto (-2%)", "Imp -2%", 0.0, "📉"),
    SUBSIDY_UP("Aumentar Subsídio", "Sub +5%", 0.0, "🤝"),
    SUBSIDY_DOWN("Cortar Subsídio", "Sub -5%", 0.0, "✂️"),
    CIVIL_DEFENSE("Defesa Civil", "Defesa", 180.0, "🚨"),
    NEGOTIATE("Negociar com Povo", "Negociar", 200.0, "🕊️"),
    CRACKDOWN("Repressão Policial", "Repressão", 90.0, "🚓")
}

enum class DisasterType(val label: String, val icon: String) {
    NONE("Nenhum", "☀️"),
    FLOOD("Enchente", "🌊"),
    QUAKE("Terremoto", "🌋"),
    DROUGHT("Seca", "🔥"),
    BLACKOUT("Apagão", "⚡"),
    TOXIC_LEAK("Vazamento Tóxico", "☣️")
}

enum class RevoltStage(val level: Int, val label: String) {
    CALM(0, "Calma"),
    UNREST(1, "Tensão"),
    STRIKE(2, "Greve Geral"),
    RIOT(3, "Motim"),
    REVOLUTION(4, "Revolução")
}

enum class EconomicCycle(val label: String, val icon: String) {
    BOOM("Boom", "🚀"),
    STABLE("Estável", "⚖️"),
    RECESSION("Recessão", "📉")
}

enum class TileType(val colorHex: Long) {
    EMPTY(0xFF1E293B),
    ROAD(0xFF334155),
    RESIDENTIAL(0xFF22C55E),
    COMMERCIAL(0xFF38BDF8),
    INDUSTRIAL(0xFFF59E0B),
    CLEAN_POWER(0xFF2DD4BF),
    FOSSIL_POWER(0xFF64748B),
    HEALTH_EDU(0xFFA78BFA),
    SECURITY(0xFF60A5FA),
    PARK(0xFF15803D)
}

enum class EventTone { INFO, GOOD, WARN, CRIT }

@Serializable
data class PersonalityState(
    val type: PersonalityType,
    val share: Float,
    val happiness: Float,
    val tension: Float
)

data class CityEvent(
    val generation: Int,
    val day: Int,
    val message: String,
    val tone: EventTone
)

data class HistoryPoint(
    val day: Int,
    val cash: Double,
    val wealth: Double,
    val gdp: Double,
    val avgHappiness: Float,
    val avgTension: Float
)

@Serializable
data class GenerationRecord(
    val generation: Int,
    val daysSurvived: Int,
    val peakWealth: Double,
    val endReason: String
)

data class CitySnapshot(
    val generation: Int,
    val day: Int,
    val cash: Double,
    val netWealth: Double,
    val peakWealth: Double,
    val debt: Double,
    val lastIncome: Double,
    val lastExpense: Double,
    val lastGdp: Double,
    val population: Int,
    val taxRate: Float,
    val subsidyRate: Float,
    val techLevel: Float,
    val pollution: Float,
    val trustInAi: Float,
    val economicCycle: EconomicCycle,
    val economicCycleValue: Float,
    val commerceSaturation: Float,
    val powerSupply: Int,
    val powerDemand: Int,
    val unemployment: Float,
    val emergencyShield: Int,
    val civilDefenseCost: Double,
    val alertType: DisasterType,
    val alertDays: Int,
    val disasterType: DisasterType,
    val disasterDays: Int,
    val revoltStage: RevoltStage,
    val personalities: List<PersonalityState>,
    val tiles: List<TileType>,
    val mapSize: Int,
    val events: List<CityEvent>,
    val history: List<HistoryPoint>,
    val generations: List<GenerationRecord>,
    val buildingsCount: Int,
    val residential: Int,
    val commercial: Int,
    val industrial: Int,
    val cleanPower: Int,
    val fossilPower: Int,
    val healthEdu: Int,
    val security: Int,
    val parks: Int
)

data class StepResult(
    val nextState: FloatArray,
    val nextMask: BooleanArray,
    val reward: Float,
    val done: Boolean,
    val isRareEvent: Boolean,
    val endReason: String?,
    val completedGeneration: GenerationRecord?,
    val snapshot: CitySnapshot
)
