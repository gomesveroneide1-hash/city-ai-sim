package com.cityai.sim

import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tanh
import kotlin.random.Random

class CitySimulation(seed: Long = 42L) {
    companion object {
        const val STATE_SIZE = 40
        const val ACTION_COUNT = 16
        const val MAP_SIZE = 10
        private const val MAX_EVENTS = 80
        private const val MAX_HISTORY = 140
        private const val MAX_GENERATIONS = 30
    }

    private val rng = Random(seed)

    private val contagion = arrayOf(
        floatArrayOf(0.00f, 0.04f, 0.02f, 0.00f, 0.00f, 0.02f, 0.05f),
        floatArrayOf(0.02f, 0.00f, 0.02f, 0.04f, 0.00f, 0.04f, 0.14f),
        floatArrayOf(0.01f, 0.03f, 0.00f, 0.08f, 0.00f, 0.01f, 0.07f),
        floatArrayOf(0.00f, 0.03f, 0.06f, 0.00f, 0.00f, 0.02f, 0.10f),
        floatArrayOf(0.02f, 0.02f, 0.01f, 0.00f, 0.00f, 0.02f, 0.03f),
        floatArrayOf(0.03f, 0.05f, 0.01f, 0.02f, 0.00f, 0.00f, 0.12f),
        floatArrayOf(0.04f, 0.10f, 0.05f, 0.07f, 0.00f, 0.06f, 0.00f)
    )

    private var generation = 0
    private var day = 0
    private var cash = 1400.0
    private var debt = 0.0
    private var tax = 0.18f
    private var subsidy = 0.10f
    private var tech = 1.0f
    private var pollution = 0.10f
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
    private var lastIncome = 159.0
    private var lastExpense = 145.0
    private var lastGdp = 884.0
    private var lastUnemployment = 0.08f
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

    fun startNewGeneration(logEvent: Boolean = true): CitySnapshot {
        generation += 1
        day = 0
        cash = 1400.0
        debt = 0.0
        tax = 0.18f
        subsidy = 0.10f
        tech = 1.0f
        pollution = 0.10f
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
            happy[i] = 0.64f
        }
        tension[0] = 0.12f
        tension[1] = 0.18f
        tension[2] = 0.12f
        tension[3] = 0.15f
        tension[4] = 0.08f
        tension[5] = 0.15f
        tension[6] = 0.28f
        pop = 160.0

        alertType = DisasterType.NONE
        alertDays = 0
        disasterType = DisasterType.NONE
        disasterDays = 0
        revoltLevel = 0
        lastIncome = 159.0
        lastExpense = 145.0
        lastGdp = 884.0
        lastUnemployment = 0.05f
        daysSinceCrisis = 0
        peakWealth = netWealth()

        initMap()
        history.clear()
        recordHistoryPoint()
        if (logEvent) {
            addEvent("Nova Cidade #$generation fundada! IA mantém a memória.", EventTone.INFO)
        } else {
            addEvent("Cidade #1 iniciada. A IA começou do zero!", EventTone.INFO)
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
        val jobs = com * 42.0 + ind * 52.0 + healthEdu * 18.0 + security * 16.0
        val unemp = clampD(1.0 - jobs / max(1.0, pop * 0.78), 0.0, 1.0).toFloat()
        lastUnemployment = unemp
        val netFlow = lastIncome - lastExpense
        val serviceRatio = (clampD((healthEdu * 200.0 + park * 100.0) / max(100.0, pop), 0.0, 1.5) / 1.5).toFloat()
        val secRatio = (clampD((security * 220.0) / max(100.0, pop), 0.0, 1.5) / 1.5).toFloat()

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
        for (i in s.indices) s[i] = s[i].coerceIn(-2f, 2f)
        return s
    }

    fun actionMask(): BooleanArray {
        val actions = CityAction.entries
        val mask = BooleanArray(ACTION_COUNT) { true }
        for (i in actions.indices) {
            if (cash < actions[i].cost) mask[i] = false
        }
        if (tax >= 0.44f) mask[CityAction.TAX_UP.ordinal] = false
        if (tax <= 0.06f) mask[CityAction.TAX_DOWN.ordinal] = false
        if (subsidy >= 0.40f) mask[CityAction.SUBSIDY_UP.ordinal] = false
        if (subsidy <= 0.00f) mask[CityAction.SUBSIDY_DOWN.ordinal] = false
        if (emergencyShield >= 6) mask[CityAction.CIVIL_DEFENSE.ordinal] = false
        val maxT = tension.maxOrNull() ?: 0f
        if (revoltLevel == 0 && maxT < 0.42f) {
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
        val prevRevolt = revoltLevel
        var rare = false

        if (cash >= action.cost) {
            cash -= action.cost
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
                    pollution = max(0f, pollution - 0.08f)
                    placeTile(TileType.PARK)
                }
                CityAction.TAX_UP -> tax = (tax + 0.02f).coerceIn(0.06f, 0.44f)
                CityAction.TAX_DOWN -> tax = (tax - 0.02f).coerceIn(0.06f, 0.44f)
                CityAction.SUBSIDY_UP -> subsidy = (subsidy + 0.05f).coerceIn(0f, 0.40f)
                CityAction.SUBSIDY_DOWN -> subsidy = (subsidy - 0.05f).coerceIn(0f, 0.40f)
                CityAction.CIVIL_DEFENSE -> {
                    emergencyShield = min(6, emergencyShield + 3)
                    addEvent("IA ativou 🚨 Defesa Civil (escudo: $emergencyShield).", EventTone.INFO)
                }
                CityAction.NEGOTIATE -> {
                    val relief = floatArrayOf(0.08f, 0.18f, 0.12f, 0.14f, 0.06f, 0.14f, 0.22f)
                    for (i in 0 until 7) {
                        tension[i] = (tension[i] - relief[i]).coerceIn(0f, 1f)
                        happy[i] = (happy[i] + 0.08f).coerceIn(0f, 1f)
                    }
                    if (revoltLevel > 0) revoltLevel -= 1
                    addEvent("IA negociou com manifestantes 🕊️ (tensão caiu).", EventTone.GOOD)
                    rare = true
                }
                CityAction.CRACKDOWN -> {
                    revoltLevel = max(0, revoltLevel - 2)
                    val tDelta = floatArrayOf(0.02f, 0.08f, 0.18f, 0.15f, -0.05f, 0.06f, 0.26f)
                    val hDelta = floatArrayOf(0f, -0.05f, -0.12f, -0.10f, 0.02f, -0.04f, -0.18f)
                    for (i in 0 until 7) {
                        tension[i] = (tension[i] + tDelta[i]).coerceIn(0f, 1f)
                        happy[i] = (happy[i] + hDelta[i]).coerceIn(0f, 1f)
                    }
                    addEvent("IA usou 🚓 repressão! Motim cedeu, mas raiva futura subiu.", EventTone.WARN)
                    rare = true
                }
            }
        }

        day += 1
        daysSinceCrisis += 1

        val (supply, demand) = powerBalance()
        val powerFactor = min(1.0, clampD(supply.toDouble() / demand.toDouble(), 0.25, 1.3))
        val housingCap = res * 70.0
        val jobs = com * 42.0 + ind * 52.0 + healthEdu * 18.0 + security * 16.0
        val unemp = clampD(1.0 - jobs / max(1.0, pop * 0.78), 0.0, 1.0)
        lastUnemployment = unemp.toFloat()
        val serviceRatio = clampD((healthEdu * 200.0 + park * 100.0) / max(100.0, pop), 0.0, 1.2)
        val secRatio = clampD((security * 220.0) / max(100.0, pop), 0.0, 1.2)

        val polDelta = ind * 0.011f + fossilPwr * 0.017f - park * 0.018f - cleanPwr * 0.005f - 0.008f
        pollution = (pollution + polDelta).coerceIn(0f, 1f)
        tech = (tech + shares[2] * healthEdu * 0.007f).coerceIn(1f, 3f)

        val strikePen = when (revoltLevel) {
            0 -> 1.0; 1 -> 0.87; 2 -> 0.68; 3 -> 0.45; else -> 0.20
        }
        val disasterPen = if (disasterType != DisasterType.NONE) 0.65 else 1.0
        val entBoost = 0.72 + happy[0] * 0.58
        val wrkBoost = 0.72 + happy[1] * 0.52
        val hedBoost = 0.76 + happy[5] * 0.44

        val gdp = (
            com * 185.0 * entBoost * hedBoost +
                ind * 210.0 * wrkBoost +
                pop * 0.65
            ) * tech * powerFactor * strikePen * disasterPen

        val evasion = max(0.0, (tax - 0.24) * 1.45)
        val taxRev = gdp * tax * clampD(1.0 - evasion, 0.35, 1.0)
        val upkeep = (
            res * 7 + com * 11 + ind * 13 +
                cleanPwr * 12 + fossilPwr * 15 +
                healthEdu * 19 + security * 16 + park * 6
            ).toDouble()
        val subCost = pop * subsidy * 0.55
        val expense = upkeep + subCost + debt * 0.02

        lastIncome = taxRev
        lastExpense = expense
        lastGdp = gdp
        cash += (taxRev - expense)

        val avgHappy = happy.average()
        val crowd = clampD(pop / max(1.0, housingCap), 0.0, 1.4)
        var growth = (avgHappy - 0.48) * 18.0 + (1.0 - crowd) * 12.0 - unemp * 9.0
        if (disasterType != DisasterType.NONE) growth -= 6.0
        if (revoltLevel >= 2) growth -= 7.0
        pop = clampD(pop + growth, 30.0, housingCap * 1.15 + 30.0)

        val taxPen = max(0.0, tax - 0.16)
        val targets = floatArrayOf(
            clampD(0.75 - taxPen * 2.2 + powerFactor * 0.2 - revoltLevel * 0.12 - unemp * 0.1, 0.05, 0.98).toFloat(),
            clampD(0.68 - unemp * 0.75 + subsidy * 0.65 - taxPen * 0.9 + powerFactor * 0.15, 0.05, 0.98).toFloat(),
            clampD(0.55 + serviceRatio * 0.42 - pollution * 0.58 + (tech - 1f) * 0.15, 0.05, 0.98).toFloat(),
            clampD(0.72 - pollution * 0.95 + park * 0.04 + cleanPwr * 0.03 - fossilPwr * 0.04, 0.05, 0.98).toFloat(),
            clampD(0.62 + secRatio * 0.35 - revoltLevel * 0.16 - abs(tax - 0.18) * 0.9, 0.05, 0.98).toFloat(),
            clampD(0.52 + com * 0.04 + park * 0.04 - taxPen * 1.3 + powerFactor * 0.18 - unemp * 0.25, 0.05, 0.98).toFloat(),
            clampD(0.45 + subsidy * 0.75 - taxPen * 1.8 - unemp * 0.45 + serviceRatio * 0.20, 0.05, 0.98).toFloat()
        )
        for (i in 0 until 7) {
            happy[i] = (happy[i] + (targets[i] - happy[i]) * 0.22f).coerceIn(0f, 1f)
        }

        val spread = FloatArray(7)
        for (r in 0 until 7) {
            var acc = 0f
            for (c in 0 until 7) acc += contagion[r][c] * max(0f, tension[c] - 0.35f)
            spread[r] = acc * 0.28f
        }
        val calm = happy[4] * 0.035f + secRatio.toFloat() * 0.025f
        for (i in 0 until 7) {
            val rawAnger = ((0.56f - happy[i]) * 0.22f).coerceIn(-0.06f, 0.15f)
            tension[i] = (tension[i] + rawAnger + spread[i] - calm).coerceIn(0f, 1f)
        }

        val avgT = tension.average().toFloat()
        val rebelT = tension[6]
        if (avgT > 0.70f || rebelT > 0.88f) {
            revoltLevel = min(4, revoltLevel + 1)
            rare = true
        } else if (avgT > 0.54f || rebelT > 0.76f) {
            revoltLevel = min(3, max(revoltLevel, 1) + if (rng.nextFloat() < 0.28f) 1 else 0)
            rare = true
        } else if (avgT < 0.42f && revoltLevel > 0) {
            revoltLevel -= 1
        }
        if (revoltLevel != prevRevolt && revoltLevel >= 2) {
            val stage = RevoltStage.entries[revoltLevel]
            addEvent("🔥 ${stage.label} começou! (Tensão média: ${(avgT * 100).toInt()}%)", EventTone.CRIT)
        } else if (prevRevolt >= 2 && revoltLevel < 2) {
            addEvent("Cidade voltou a se acalmar após a crise.", EventTone.GOOD)
        }

        if (revoltLevel >= 2) {
            cash -= revoltLevel * 28.0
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
            disasterDmg = (140.0 + pop * 0.30) * mit
            cash -= disasterDmg
            for (i in 0 until 7) happy[i] = (happy[i] - 0.06f * mit.toFloat()).coerceIn(0f, 1f)
            if (emergencyShield > 0) {
                emergencyShield -= 1
                addEvent("Defesa Civil reduziu 70% do dano do ${disasterType.label}!", EventTone.GOOD)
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
                    addEvent("⚡ Alerta de Apagão! Falta energia (${supply}/${demand}).", EventTone.WARN)
                }
                pollution > 0.60f && rng.nextFloat() < 0.13f -> {
                    alertType = DisasterType.TOXIC_LEAK; alertDays = 2; rare = true
                    addEvent("☣️ Alerta de Vazamento Tóxico! Poluição crítica.", EventTone.WARN)
                }
                day > 16 && rng.nextFloat() < 0.032f -> {
                    val natural = listOf(DisasterType.FLOOD, DisasterType.QUAKE, DisasterType.DROUGHT)
                    alertType = natural[rng.nextInt(natural.size)]
                    alertDays = 3
                    rare = true
                    addEvent("${alertType.icon} Alerta meteorológico: ${alertType.label} em 3 dias!", EventTone.WARN)
                }
            }
        }

        val curWealth = netWealth()
        if (curWealth > peakWealth) peakWealth = curWealth
        if (curWealth > bestEverWealth && day > 10 && bestEverWealth > 0.0 && curWealth > bestEverWealth * 1.25) {
            bestEverWealth = curWealth
            addEvent("🏆 Novo recorde de riqueza: $${curWealth.toInt()}!", EventTone.GOOD)
        } else if (bestEverWealth == 0.0) {
            bestEverWealth = curWealth
        }

        var done = false
        var endReason: String? = null
        when {
            cash < -500.0 -> {
                done = true; endReason = "Falência"; rare = true
            }
            revoltLevel >= 4 && rng.nextFloat() < 0.40f -> {
                done = true; endReason = "Revolução"; rare = true
            }
            day >= 220 -> {
                done = true; endReason = "Era Próspera"
            }
        }

        val dWealth = tanh((curWealth - prevWealth) / 260.0)
        val dFlow = tanh((taxRev - expense) / 160.0)
        val dGdp = tanh(gdp / 1200.0) * 0.30
        val revoltPen = revoltLevel * 0.22 + max(0.0, avgT - 0.48) * 0.40
        val happyBonus = (happy.average() - 0.50) * 0.25
        val dmgPen = tanh(disasterDmg / 180.0) * 0.30
        val polPen = max(0.0, pollution - 0.50) * 0.25
        var reward = dWealth * 0.85 + dFlow * 0.60 + dGdp + happyBonus - revoltPen - dmgPen - polPen
        if (endReason == "Falência" || endReason == "Revolução") reward -= 2.5
        if (endReason == "Era Próspera") reward += 1.5
        val finalReward = reward.coerceIn(-3.0, 3.0).toFloat()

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
            powerSupply = supply,
            powerDemand = demand,
            unemployment = lastUnemployment,
            emergencyShield = emergencyShield,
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

    private fun powerBalance(): Pair<Int, Int> {
        val supply = cleanPwr * 14 + fossilPwr * 18
        val demand = res * 3 + com * 5 + ind * 7 + healthEdu * 2
        return supply to max(1, demand)
    }

    private fun netWealth(): Double {
        val assets = (
            res * 160 + com * 220 + ind * 250 +
                cleanPwr * 300 + fossilPwr * 140 +
                healthEdu * 260 + security * 200 + park * 110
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
