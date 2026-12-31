package com.cityai.sim

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

class CitySimulation(seed: Long = 42L) {
    companion object {
        const val SIM_CONTRACT_VERSION = 2
        const val STATE_SIZE = 43
        const val ACTION_COUNT = 16
        const val MAP_SIZE = 10
        private const val MAX_EVENTS = 80
        private const val MAX_HISTORY = 140
        private const val MAX_GENERATIONS = 30

        val FEATURE_NAMES: List<String> = listOf(
            "cash_asinh", "net_flow_asinh", "gdp_asinh", "debt_asinh",
            "tax_rate", "subsidy_rate", "housing_occ", "power_ratio",
            "unemployment", "pollution", "service_ratio", "security_ratio",
            "tech_level", "emergency_shield", "disaster_alert", "disaster_active",
            "revolt_level", "days_since_crisis", "population_asinh",
            "happy_ent", "happy_wrk", "happy_aca", "happy_eco", "happy_con", "happy_hed", "happy_reb",
            "tens_ent", "tens_wrk", "tens_aca", "tens_eco", "tens_con", "tens_hed", "tens_reb",
            "share_ent", "share_wrk", "share_aca", "share_eco", "share_con", "share_hed", "share_reb",
            "economic_cycle", "trust_in_ai", "commerce_saturation"
        )

        val ACTION_NAMES: List<String> = CityAction.entries.map { it.name }
    }

    private val rng = Random(seed)

    private val contagion = arrayOf(
        floatArrayOf(0.00f, 0.04f, 0.02f, 0.00f, 0.00f, 0.02f, 0.06f),
        floatArrayOf(0.02f, 0.00f, 0.02f, 0.04f, 0.00f, 0.04f, 0.16f),
        floatArrayOf(0.01f, 0.03f, 0.00f, 0.08f, 0.00f, 0.01f, 0.08f),
        floatArrayOf(0.00f, 0.03f, 0.06f, 0.00f, 0.00f, 0.02f, 0.11f),
        floatArrayOf(0.02f, 0.02f, 0.01f, 0.00f, 0.00f, 0.02f, 0.03f),
        floatArrayOf(0.03f, 0.05f, 0.01f, 0.02f, 0.00f, 0.00f, 0.13f),
        floatArrayOf(0.04f, 0.10f, 0.05f, 0.07f, 0.00f, 0.06f, 0.00f)
    )

    private var generation = 0
    private var day = 0
    private var cyclePhase = 0.2
    private var cycleValue = 0f
    private var cash = 1500.0
    private var debt = 0.0
    private var tax = 0.18f
    private var subsidy = 0.10f
    private var tech = 1.0f
    private var pollution = 0.12f
    private var trustInAi = 0.62f
    private var commerceSaturation = 0f
    private var emergencyShield = 0

    private var res = 3
    private var com = 2
    private var ind = 2
    private var cleanPwr = 1
    private var fossilPwr = 1
    private var healthEdu = 1
    private var security = 1
    private var park = 1

    private val shares = FloatArray(7)
    private val happy = FloatArray(7)
    private val tension = FloatArray(7)
    private var pop = 160.0

    private var alertType = DisasterType.NONE
    private var alertDays = 0
    private var disasterType = DisasterType.NONE
    private var disasterDays = 0
    private var revoltLevel = 0
    private var lastIncome = 172.0
    private var lastExpense = 158.0
    private var lastGdp = 955.0
    private var lastUnemployment = 0.05f
    private var peakWealth = 0.0
    private var bestEverWealth = 0.0
    private var daysSinceCrisis = 0

    private val tiles = Array(MAP_SIZE * MAP_SIZE) { TileType.EMPTY }
    private val events = ArrayDeque<CityEvent>()
    private val history = ArrayDeque<HistoryPoint>()
    private val generations = ArrayDeque<GenerationRecord>()

    init {
        startNewGeneration(logEvent = false)
    }

    fun restoreGenerations(records: List<GenerationRecord>) {
        generations.clear()
        records.take(MAX_GENERATIONS).forEach { generations.addLast(it) }
        val maxGen = records.maxOfOrNull { it.generation } ?: 0
        if (maxGen >= generation) generation = maxGen + 1
        val maxBest = records.maxOfOrNull { it.peakWealth } ?: 0.0
        if (maxBest > bestEverWealth) bestEverWealth = maxBest
    }

    fun actionCost(action: CityAction): Double = when (action) {
        CityAction.CIVIL_DEFENSE -> 180.0 + pop * 0.55
        CityAction.NEGOTIATE -> 200.0 + pop * 0.25
        else -> action.cost
    }

    fun startNewGeneration(logEvent: Boolean = true): CitySnapshot {
        generation += 1
        day = 0
        cyclePhase = 0.2
        cycleValue = sin(cyclePhase).toFloat()
        cash = 1500.0
        debt = 0.0
        tax = 0.18f
        subsidy = 0.10f
        tech = 1.0f
        pollution = 0.12f
        trustInAi = 0.62f
        commerceSaturation = 0f
        emergencyShield = 0

        res = 3
        com = 2
        ind = 2
        cleanPwr = 1
        fossilPwr = 1
        healthEdu = 1
        security = 1
        park = 1

        val types = PersonalityType.entries
        for (i in 0 until 7) {
            shares[i] = types[i].baseShare
            happy[i] = 0.62f
        }
        tension[0] = 0.14f
        tension[1] = 0.20f
        tension[2] = 0.14f
        tension[3] = 0.16f
        tension[4] = 0.09f
        tension[5] = 0.16f
        tension[6] = 0.30f
        pop = 160.0

        alertType = DisasterType.NONE
        alertDays = 0
        disasterType = DisasterType.NONE
        disasterDays = 0
        revoltLevel = 0
        lastIncome = 172.0
        lastExpense = 158.0
        lastGdp = 955.0
        lastUnemployment = 0.05f
        daysSinceCrisis = 0
        peakWealth = netWealth()

        initMap()
        history.clear()
        recordHistoryPoint()
        if (logEvent) {
            addEvent("Nova Cidade #$generation fundada! IA mantém a memória.", EventTone.INFO)
        } else {
            addEvent("Cidade #1 iniciada (v0.3.2: recompensas e máscara calibradas).", EventTone.INFO)
        }
        return snapshot()
    }

    private fun initMap() {
        for (i in tiles.indices) tiles[i] = TileType.EMPTY
        for (i in 0 until MAP_SIZE) {
            tiles[4 * MAP_SIZE + i] = TileType.ROAD
            tiles[i * MAP_SIZE + 4] = TileType.ROAD
        }
        repeat(res) { placeTile(TileType.RESIDENTIAL) }
        repeat(com) { placeTile(TileType.COMMERCIAL) }
        repeat(ind) { placeTile(TileType.INDUSTRIAL) }
        repeat(cleanPwr) { placeTile(TileType.CLEAN_POWER) }
        repeat(fossilPwr) { placeTile(TileType.FOSSIL_POWER) }
        repeat(healthEdu) { placeTile(TileType.HEALTH_EDU) }
        repeat(security) { placeTile(TileType.SECURITY) }
        repeat(park) { placeTile(TileType.PARK) }
    }

    private fun placeTile(type: TileType) {
        var bestIdx = -1
        var bestScore = -1e9
        for (r in 0 until MAP_SIZE) {
            for (c in 0 until MAP_SIZE) {
                val idx = r * MAP_SIZE + c
                if (tiles[idx] != TileType.EMPTY) continue
                val distCenter = abs(r - 4.5) + abs(c - 4.5)
                val nearRoad = if (r == 3 || r == 5 || c == 3 || c == 5) 2.5 else 0.0
                val score = when (type) {
                    TileType.COMMERCIAL, TileType.HEALTH_EDU, TileType.SECURITY ->
                        nearRoad - distCenter * 0.8
                    TileType.INDUSTRIAL, TileType.FOSSIL_POWER ->
                        distCenter * 0.7 - nearRoad * 0.2
                    TileType.PARK, TileType.CLEAN_POWER ->
                        rng.nextDouble() * 2.0 + (if (r < 4 || c < 4) 0.6 else 0.0)
                    else -> nearRoad * 0.5 - distCenter * 0.35
                } + rng.nextDouble() * 0.45
                if (score > bestScore) {
                    bestScore = score
                    bestIdx = idx
                }
            }
        }
        if (bestIdx >= 0) tiles[bestIdx] = type
    }

    private fun emptyTilesCount(): Int = tiles.count { it == TileType.EMPTY }

    fun triggerDisaster(type: DisasterType) {
        if (type == DisasterType.NONE) return
        alertType = type
        alertDays = 2
        addEvent("Sandbox: alerta de ${type.icon} ${type.label} (2 dias)!", EventTone.WARN)
    }

    fun currentState(): FloatArray {
        val (supply, demand) = powerBalance()
        val housingCap = max(1.0, res * 70.0)
        val jobs = com * 38.0 + ind * 52.0 + healthEdu * 18.0 + security * 16.0
        val unemp = clampD(1.0 - jobs / max(1.0, pop * 0.78), 0.0, 1.0).toFloat()
        lastUnemployment = unemp
        val netFlow = lastIncome - lastExpense
        val serviceRatio = (clampD((healthEdu * 200.0 + sqrt(park.toDouble()) * 90.0) / max(100.0, pop), 0.0, 1.5) / 1.5).toFloat()
        val secRatio = (clampD((security * 180.0) / max(100.0, pop), 0.0, 1.8) / 1.8).toFloat()

        val s = FloatArray(STATE_SIZE)
        var k = 0
        s[k++] = (asinh(cash / 500.0) / 4.0).toFloat()
        s[k++] = (asinh(netFlow / 120.0) / 3.0).toFloat()
        s[k++] = (asinh(lastGdp / 500.0) / 4.0).toFloat()
        s[k++] = (asinh(debt / 500.0) / 4.0).toFloat()
        s[k++] = tax / 0.45f
        s[k++] = subsidy / 0.40f
        s[k++] = (clampD(pop / housingCap, 0.0, 1.5) / 1.5).toFloat()
        s[k++] = (clampD(supply.toDouble() / demand.toDouble(), 0.0, 2.0) / 2.0).toFloat()
        s[k++] = unemp
        s[k++] = pollution.coerceIn(0f, 1f)
        s[k++] = serviceRatio
        s[k++] = secRatio
        s[k++] = ((tech - 1f) / 2f).coerceIn(0f, 1f)
        s[k++] = (emergencyShield / 6f).coerceIn(0f, 1f)
        s[k++] = if (alertType != DisasterType.NONE) 1f else 0f
        s[k++] = if (disasterType != DisasterType.NONE) 1f else 0f
        s[k++] = revoltLevel / 4f
        s[k++] = (daysSinceCrisis / 50f).coerceIn(0f, 1f)
        s[k++] = (asinh(pop / 250.0) / 4.0).coerceIn(0.0, 1.0).toFloat()
        for (i in 0 until 7) s[k++] = happy[i]
        for (i in 0 until 7) s[k++] = tension[i]
        for (i in 0 until 7) s[k++] = shares[i] * 3f
        s[k++] = cycleValue.coerceIn(-1f, 1f)
        s[k++] = trustInAi.coerceIn(0f, 1f)
        s[k++] = commerceSaturation.coerceIn(0f, 1f)
        for (i in s.indices) s[i] = s[i].coerceIn(-2f, 2f)
        return s
    }

    fun actionMask(): BooleanArray {
        val actions = CityAction.entries
        val mask = BooleanArray(ACTION_COUNT) { true }
        for (i in actions.indices) {
            val cost = actionCost(actions[i])
            // FIX CRÍTICO: ações grátis (Imposto/Subsídio/Poupar) continuam liberadas com caixa negativo!
            if (cost > 0.0 && cash < cost) mask[i] = false
        }
        if (tax >= 0.44f) mask[CityAction.TAX_UP.ordinal] = false
        if (tax <= 0.06f) mask[CityAction.TAX_DOWN.ordinal] = false
        if (subsidy >= 0.40f) mask[CityAction.SUBSIDY_UP.ordinal] = false
        if (subsidy <= 0.00f) mask[CityAction.SUBSIDY_DOWN.ordinal] = false
        if (emergencyShield >= 6) mask[CityAction.CIVIL_DEFENSE.ordinal] = false
        val maxT = tension.maxOrNull() ?: 0f
        if (revoltLevel == 0 && maxT < 0.40f) {
            mask[CityAction.NEGOTIATE.ordinal] = false
            mask[CityAction.CRACKDOWN.ordinal] = false
        }
        if (emptyTilesCount() <= 0) {
            for (i in 1..8) mask[i] = false
        }
        return mask
    }

    fun step(actionIndex: Int): StepResult {
        val action = CityAction.entries[actionIndex.coerceIn(0, ACTION_COUNT - 1)]
        val prevWealth = netWealth()
        val prevGdp = lastGdp
        val prevRevolt = revoltLevel
        val wasCrisisOrAlert = (alertType != DisasterType.NONE || disasterType != DisasterType.NONE)
        var boughtShieldInCrisis = false
        val cost = actionCost(action)
        var rare = false

        if (cost == 0.0 || cash >= cost) {
            cash -= cost
            when (action) {
                CityAction.HOLD -> Unit
                CityAction.BUILD_RESIDENTIAL -> { res += 1; placeTile(TileType.RESIDENTIAL) }
                CityAction.BUILD_COMMERCIAL -> { com += 1; placeTile(TileType.COMMERCIAL) }
                CityAction.BUILD_INDUSTRIAL -> { ind += 1; placeTile(TileType.INDUSTRIAL) }
                CityAction.BUILD_CLEAN_POWER -> { cleanPwr += 1; placeTile(TileType.CLEAN_POWER) }
                CityAction.BUILD_FOSSIL_POWER -> { fossilPwr += 1; placeTile(TileType.FOSSIL_POWER) }
                CityAction.BUILD_HEALTH_EDU -> {
                    healthEdu += 1
                    tech = min(3f, tech + 0.05f)
                    placeTile(TileType.HEALTH_EDU)
                }
                CityAction.BUILD_SECURITY -> { security += 1; placeTile(TileType.SECURITY) }
                CityAction.BUILD_PARK -> {
                    park += 1
                    pollution = max(0f, pollution - (0.05 / sqrt(park.toDouble())).toFloat())
                    placeTile(TileType.PARK)
                }
                CityAction.TAX_UP -> tax = (tax + 0.02f).coerceIn(0.06f, 0.44f)
                CityAction.TAX_DOWN -> tax = (tax - 0.02f).coerceIn(0.06f, 0.44f)
                CityAction.SUBSIDY_UP -> subsidy = (subsidy + 0.05f).coerceIn(0f, 0.40f)
                CityAction.SUBSIDY_DOWN -> subsidy = (subsidy - 0.05f).coerceIn(0f, 0.40f)
                CityAction.CIVIL_DEFENSE -> {
                    emergencyShield = min(6, emergencyShield + 3)
                    if (wasCrisisOrAlert) boughtShieldInCrisis = true
                    addEvent("IA ativou 🚨 Defesa Civil (custo $${cost.toInt()}, escudo: $emergencyShield).", EventTone.INFO)
                }
                CityAction.NEGOTIATE -> {
                    for (i in 0 until 7) {
                        tension[i] = (tension[i] - 0.14f).coerceIn(0f, 1f)
                        happy[i] = (happy[i] + 0.07f).coerceIn(0f, 1f)
                    }
                    trustInAi = (trustInAi + 0.06f).coerceIn(0f, 1f)
                    if (revoltLevel > 0) revoltLevel -= 1
                    addEvent("IA negociou 🕊️ (tensão caiu e confiança subiu).", EventTone.GOOD)
                    rare = true
                }
                CityAction.CRACKDOWN -> {
                    revoltLevel = max(0, revoltLevel - 2)
                    trustInAi = (trustInAi - 0.14f).coerceIn(0f, 1f)
                    val tDelta = floatArrayOf(0.04f, 0.10f, 0.20f, 0.16f, -0.04f, 0.08f, 0.30f)
                    val hDelta = floatArrayOf(0f, -0.06f, -0.14f, -0.12f, 0.02f, -0.05f, -0.20f)
                    for (i in 0 until 7) {
                        tension[i] = (tension[i] + tDelta[i]).coerceIn(0f, 1f)
                        happy[i] = (happy[i] + hDelta[i]).coerceIn(0f, 1f)
                    }
                    addEvent("IA usou 🚓 repressão! Motim caiu, mas confiança despencou.", EventTone.WARN)
                    rare = true
                }
            }
        }

        day += 1
        daysSinceCrisis += 1
        cycleValue = sin(day * 2.0 * PI / 90.0 + cyclePhase).toFloat()
        val cycleMult = 1.0 + 0.18 * cycleValue

        val (supply, demand) = powerBalance()
        val powerFactor = min(1.0, clampD(supply.toDouble() / demand.toDouble(), 0.25, 1.3))
        val housingCap = res * 70.0
        val jobs = com * 38.0 + ind * 52.0 + healthEdu * 18.0 + security * 16.0
        val unemp = clampD(1.0 - jobs / max(1.0, pop * 0.78), 0.0, 1.0)
        lastUnemployment = unemp.toFloat()
        val serviceRatio = clampD((healthEdu * 200.0 + sqrt(park.toDouble()) * 90.0) / max(100.0, pop), 0.0, 1.2)
        val secRatio = clampD((security * 180.0) / max(100.0, pop), 0.0, 1.8)
        val overPolice = max(0.0, secRatio - 0.75)

        val polDelta = ind * 0.017 + fossilPwr * 0.022 - sqrt(park.toDouble()) * 0.032 - cleanPwr * 0.005 - 0.004
        pollution = (pollution + polDelta.toFloat()).coerceIn(0f, 1f)
        tech = (tech + shares[2] * healthEdu * 0.006f).coerceIn(1f, 3f)

        val comDemand = (pop / 85.0) * (0.75 + happy[5] * 0.55) + ind * 1.15
        val effCom = min(com.toDouble(), comDemand) + max(0.0, com - comDemand) * 0.22
        commerceSaturation = clampD(max(0.0, com - comDemand) / max(1.0, com.toDouble()), 0.0, 1.0).toFloat()

        val strikePen = when (revoltLevel) {
            0 -> 1.0; 1 -> 0.86; 2 -> 0.65; 3 -> 0.42; else -> 0.18
        }
        val disasterPen = if (disasterType != DisasterType.NONE) 0.65 else 1.0
        val entBoost = 0.72 + happy[0] * 0.55
        val wrkBoost = 0.72 + happy[1] * 0.52
        val hedBoost = 0.76 + happy[5] * 0.42

        val gdp = (
            effCom * 190.0 * entBoost * hedBoost +
                ind * 210.0 * wrkBoost +
                pop * 0.60
            ) * tech * powerFactor * strikePen * disasterPen * cycleMult

        val evasion = max(0.0, (tax - 0.22) * 1.75)
        val taxRev = gdp * tax * clampD(1.0 - evasion, 0.30, 1.0)
        val totalB = res + com + ind + cleanPwr + fossilPwr + healthEdu + security + park
        val scaleUpkeep = 1.0 + max(0, totalB - 18) * 0.015
        val upkeep = (
            res * 7 + com * 13 + ind * 14 +
                cleanPwr * 12 + fossilPwr * 16 +
                healthEdu * 20 + security * 18 + park * 8
            ) * scaleUpkeep
        val subCost = pop * subsidy * 0.58
        val expense = upkeep + subCost + debt * 0.02

        lastIncome = taxRev
        lastExpense = expense
        lastGdp = gdp
        cash += (taxRev - expense)

        val crowd = clampD(pop / max(1.0, housingCap), 0.0, 1.4)
        var growth = (happy.average() - 0.48) * 18.0 + (1.0 - crowd) * 12.0 - unemp * 9.0
        if (disasterType != DisasterType.NONE) growth -= 6.0
        if (revoltLevel >= 2) growth -= 7.0
        pop = clampD(pop + growth, 30.0, housingCap * 1.15 + 30.0)

        val taxPen = max(0.0, tax - 0.15)
        val cashPen = if (cash < 0.0) 0.14 else 0.0
        val parkH = sqrt(park.toDouble()) * 0.045
        val targets = floatArrayOf(
            clampD(0.74 - taxPen * 2.6 + powerFactor * 0.2 - revoltLevel * 0.14 - cashPen * 0.8, 0.05, 0.98).toFloat(),
            clampD(0.68 - unemp * 0.8 + subsidy * 0.65 - taxPen * 1.1 - cashPen, 0.05, 0.98).toFloat(),
            clampD(0.56 + serviceRatio * 0.40 - pollution * 0.62 - overPolice * 0.28, 0.05, 0.98).toFloat(),
            clampD(0.72 - pollution * 0.95 + parkH + cleanPwr * 0.03 - fossilPwr * 0.05, 0.05, 0.98).toFloat(),
            clampD(0.60 + min(secRatio, 0.9) * 0.30 - revoltLevel * 0.16 - abs(tax - 0.18) * 0.9, 0.05, 0.98).toFloat(),
            clampD(0.52 + min(com, 6) * 0.04 + parkH - taxPen * 1.4 - unemp * 0.25 - cashPen * 0.7, 0.05, 0.98).toFloat(),
            clampD(0.46 + subsidy * 0.72 - taxPen * 2.3 - unemp * 0.50 - overPolice * 0.40 - cashPen, 0.05, 0.98).toFloat()
        )
        for (i in 0 until 7) {
            happy[i] = (happy[i] + (targets[i] - happy[i]) * 0.24f).coerceIn(0f, 1f)
        }

        if (cash < 0.0) trustInAi = (trustInAi - 0.015f).coerceIn(0f, 1f)
        if (revoltLevel >= 2) trustInAi = (trustInAi - 0.020f).coerceIn(0f, 1f)
        if (overPolice > 0.2) trustInAi = (trustInAi - 0.008f).coerceIn(0f, 1f)
        if (cash > 200.0 && revoltLevel == 0) trustInAi = (trustInAi + 0.006f).coerceIn(0f, 1f)

        val trustAmp = 1.0f + (0.60f - trustInAi) * 0.9f
        val spread = FloatArray(7)
        for (r in 0 until 7) {
            var acc = 0f
            for (c in 0 until 7) acc += contagion[r][c] * max(0f, tension[c] - 0.30f)
            spread[r] = acc * 0.32f * trustAmp
        }
        val calm = happy[4] * 0.016f + min(secRatio, 0.7).toFloat() * 0.010f
        for (i in 0 until 7) {
            var rawAnger = ((0.57f - happy[i]) * 0.24f * trustAmp).coerceIn(-0.05f, 0.16f)
            if (i == 6) rawAnger += (if (tax > 0.24f) 0.018f else 0f) + (overPolice * 0.045).toFloat()
            if (i == 2) rawAnger += (overPolice * 0.028).toFloat()
            tension[i] = (tension[i] + rawAnger + spread[i] - calm).coerceIn(0f, 1f)
        }

        val avgT = tension.average().toFloat()
        if (revoltLevel == 0 && (avgT > 0.42f || tension[6] > 0.72f)) {
            revoltLevel = 1; rare = true
        } else if (revoltLevel == 1 && (avgT > 0.50f || (tension[6] > 0.85f && avgT > 0.35f))) {
            revoltLevel = 2; rare = true
        } else if (revoltLevel == 2 && (avgT > 0.60f || (tension[6] > 0.92f && avgT > 0.44f))) {
            revoltLevel = 3; rare = true
        } else if (revoltLevel == 3 && avgT > 0.70f && tension[6] > 0.78f) {
            revoltLevel = 4; rare = true
        } else if (avgT < 0.36f && revoltLevel > 0) {
            revoltLevel -= 1
        }
        if (revoltLevel != prevRevolt && revoltLevel >= 2) {
            val st = RevoltStage.entries[revoltLevel]
            addEvent("🔥 ${st.label}! Tensão ${(avgT * 100).toInt()}% • Confiança ${(trustInAi * 100).toInt()}%", EventTone.CRIT)
        } else if (prevRevolt >= 2 && revoltLevel < 2) {
            addEvent("Ordem restabelecida após a crise social.", EventTone.GOOD)
        }

        if (revoltLevel >= 2) {
            cash -= revoltLevel * 32.0
            daysSinceCrisis = 0
        }

        var disasterDmg = 0.0
        if (alertType != DisasterType.NONE) {
            alertDays -= 1
            if (alertDays <= 0) {
                disasterType = alertType
                disasterDays = 2
                alertType = DisasterType.NONE
                addEvent("${disasterType.icon} ${disasterType.label} atingiu a cidade!", EventTone.CRIT)
                rare = true
            }
        } else if (disasterType != DisasterType.NONE) {
            val mit = if (emergencyShield > 0) 0.30 else 1.0
            disasterDmg = (150.0 + pop * 0.35) * mit
            cash -= disasterDmg
            for (i in 0 until 7) happy[i] = (happy[i] - 0.07f * mit.toFloat()).coerceIn(0f, 1f)
            if (emergencyShield > 0) {
                emergencyShield -= 1
                trustInAi = (trustInAi + 0.03f).coerceIn(0f, 1f)
                addEvent("Defesa Civil mitigou 70% do ${disasterType.label}!", EventTone.GOOD)
            } else {
                trustInAi = (trustInAi - 0.06f).coerceIn(0f, 1f)
            }
            disasterDays -= 1
            daysSinceCrisis = 0
            rare = true
            if (disasterDays <= 0) {
                addEvent("${disasterType.label} passou. Cidade em recuperação.", EventTone.INFO)
                disasterType = DisasterType.NONE
            }
        } else {
            when {
                supply < demand && rng.nextFloat() < 0.16f -> {
                    alertType = DisasterType.BLACKOUT; alertDays = 2; rare = true
                    addEvent("⚡ Alerta de Apagão! Falta energia ($supply/$demand).", EventTone.WARN)
                }
                pollution > 0.58f && rng.nextFloat() < 0.14f -> {
                    alertType = DisasterType.TOXIC_LEAK; alertDays = 2; rare = true
                    addEvent("☣️ Alerta de Vazamento Tóxico! Poluição ${(pollution * 100).toInt()}%.", EventTone.WARN)
                }
                day > 16 && rng.nextFloat() < 0.034f -> {
                    val natural = listOf(DisasterType.FLOOD, DisasterType.QUAKE, DisasterType.DROUGHT)
                    alertType = natural[rng.nextInt(natural.size)]
                    alertDays = 3; rare = true
                    addEvent("${alertType.icon} Alerta: ${alertType.label} em 3 dias!", EventTone.WARN)
                }
            }
        }

        val curWealth = netWealth()
        if (curWealth > peakWealth) peakWealth = curWealth
        if (curWealth > bestEverWealth && day > 10 && bestEverWealth > 0.0 && curWealth > bestEverWealth * 1.25) {
            bestEverWealth = curWealth
            addEvent("🏆 Recorde histórico de riqueza: $${curWealth.toInt()}!", EventTone.GOOD)
        } else if (bestEverWealth == 0.0) {
            bestEverWealth = curWealth
        }

        var done = false
        var endReason: String? = null
        when {
            cash < -500.0 -> { done = true; endReason = "Falência"; rare = true }
            revoltLevel >= 4 && day > 10 && rng.nextFloat() < 0.42f -> { done = true; endReason = "Revolução"; rare = true }
            day >= 220 -> { done = true; endReason = "Era Próspera" }
        }

        // Recompensa calibrada v0.3.2:
        // 1) Patrimônio reconhece 88-92% do custo de obras (não pune investir!)
        // 2) PIB premia CRESCIMENTO (não dá +0.16 grátis só por estar parado!)
        // 3) Defesa Civil em alerta recebe bônus claro de prevenção!
        // 4) Penalidade/bônus final fora do clamp intermediário (sinal forte contra falência!)
        val dWealth = tanh((curWealth - prevWealth) / 300.0)
        val dFlow = tanh((taxRev - expense) / 180.0)
        val dGdp = tanh((gdp - prevGdp) / 250.0) * 0.28 + tanh(gdp / 3000.0) * 0.08
        val revoltPen = revoltLevel * 0.14 + max(0.0, avgT - 0.45) * 0.25
        val happyBonus = (happy.average() - 0.50) * 0.16 + (trustInAi - 0.50) * 0.10
        val dmgPen = tanh(disasterDmg / 200.0) * 0.22
        val polPen = max(0.0, pollution - 0.45) * 0.18
        val prepBonus = if (boughtShieldInCrisis) 0.35 else 0.0
        var reward = (dWealth * 0.42 + dFlow * 0.36 + dGdp + happyBonus + prepBonus - revoltPen - dmgPen - polPen)
            .coerceIn(-1.2, 1.2)
        if (endReason == "Falência" || endReason == "Revolução") reward -= 1.2
        if (endReason == "Era Próspera") reward += 1.0
        val finalReward = reward.coerceIn(-2.4, 2.2).toFloat()

        recordHistoryPoint()

        var completed: GenerationRecord? = null
        if (done && endReason != null) {
            completed = GenerationRecord(generation, day, peakWealth, endReason)
            generations.addFirst(completed)
            while (generations.size > MAX_GENERATIONS) generations.removeLast()
            val tone = if (endReason == "Era Próspera") EventTone.GOOD else EventTone.CRIT
            addEvent("Cidade #$generation encerrou ($endReason) no dia $day! Pico: $${peakWealth.toInt()}", tone)
            startNewGeneration(logEvent = true)
        }

        return StepResult(
            nextState = currentState(),
            nextMask = actionMask(),
            reward = finalReward,
            done = done,
            isRareEvent = rare,
            endReason = endReason,
            completedGeneration = completed,
            snapshot = snapshot()
        )
    }

    fun snapshot(): CitySnapshot {
        val (supply, demand) = powerBalance()
        val pList = PersonalityType.entries.mapIndexed { idx, type ->
            PersonalityState(type, shares[idx], happy[idx], tension[idx])
        }
        val eco = when {
            cycleValue > 0.35f -> EconomicCycle.BOOM
            cycleValue < -0.35f -> EconomicCycle.RECESSION
            else -> EconomicCycle.STABLE
        }
        return CitySnapshot(
            generation = generation,
            day = day,
            cash = cash,
            netWealth = netWealth(),
            peakWealth = peakWealth,
            debt = debt,
            lastIncome = lastIncome,
            lastExpense = lastExpense,
            lastGdp = lastGdp,
            population = pop.toInt(),
            taxRate = tax,
            subsidyRate = subsidy,
            techLevel = tech,
            pollution = pollution,
            trustInAi = trustInAi,
            economicCycle = eco,
            economicCycleValue = cycleValue,
            commerceSaturation = commerceSaturation,
            powerSupply = supply,
            powerDemand = demand,
            unemployment = lastUnemployment,
            emergencyShield = emergencyShield,
            civilDefenseCost = actionCost(CityAction.CIVIL_DEFENSE),
            alertType = alertType,
            alertDays = alertDays,
            disasterType = disasterType,
            disasterDays = disasterDays,
            revoltStage = RevoltStage.entries[revoltLevel],
            personalities = pList,
            tiles = tiles.toList(),
            mapSize = MAP_SIZE,
            events = events.toList(),
            history = history.toList(),
            generations = generations.toList(),
            buildingsCount = res + com + ind + cleanPwr + fossilPwr + healthEdu + security + park,
            residential = res,
            commercial = com,
            industrial = ind,
            cleanPower = cleanPwr,
            fossilPower = fossilPwr,
            healthEdu = healthEdu,
            security = security,
            parks = park
        )
    }

    internal fun configureForTest(
        ind: Int = this.ind,
        fossilPwr: Int = this.fossilPwr,
        park: Int = this.park,
        security: Int = this.security,
        com: Int = this.com,
        res: Int = this.res,
        tax: Float = this.tax,
        subsidy: Float = this.subsidy,
        pop: Double = this.pop
    ) {
        this.ind = ind; this.fossilPwr = fossilPwr; this.park = park
        this.security = security; this.com = com; this.res = res
        this.tax = tax; this.subsidy = subsidy; this.pop = pop
    }

    private fun powerBalance(): Pair<Int, Int> {
        val supply = cleanPwr * 18 + fossilPwr * 22
        val demand = res * 3 + com * 5 + ind * 7 + healthEdu * 2
        return supply to max(1, demand)
    }

    private fun netWealth(): Double {
        val assets = (
            res * 180 + com * 235 + ind * 270 +
                cleanPwr * 310 + fossilPwr * 150 +
                healthEdu * 280 + security * 210 + park * 125
            ).toDouble()
        return cash + assets - debt
    }

    private fun recordHistoryPoint() {
        history.addLast(
            HistoryPoint(
                day = day,
                cash = cash,
                wealth = netWealth(),
                gdp = lastGdp,
                avgHappiness = happy.average().toFloat(),
                avgTension = tension.average().toFloat()
            )
        )
        while (history.size > MAX_HISTORY) history.removeFirst()
    }

    private fun addEvent(msg: String, tone: EventTone) {
        events.addFirst(CityEvent(generation, day, msg, tone))
        while (events.size > MAX_EVENTS) events.removeLast()
    }

    private fun clampD(v: Double, lo: Double, hi: Double): Double = max(lo, min(hi, v))
}
