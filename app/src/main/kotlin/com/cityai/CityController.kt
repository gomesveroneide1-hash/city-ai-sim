package com.cityai

import android.content.Context
import com.cityai.ai.BrainSnapshot
import com.cityai.ai.CityAgent
import com.cityai.sim.CityAction
import com.cityai.sim.CitySimulation
import com.cityai.sim.CitySnapshot
import com.cityai.sim.DisasterType
import com.cityai.sim.GenerationRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

enum class SimSpeed(val label: String, val delayMs: Long, val stepsPerTick: Int) {
    PAUSE("⏸", 200L, 0),
    X1("1x", 850L, 1),
    X5("5x", 180L, 1),
    X20("20x", 45L, 1),
    TURBO("⚡", 24L, 6)
}

data class AppUiState(
    val city: CitySnapshot,
    val brain: BrainSnapshot,
    val speed: SimSpeed = SimSpeed.X1,
    val learningEnabled: Boolean = true,
    val lastActionLabel: String = "Aguardando 1ª decisão",
    val lastActionIcon: String = "🤖",
    val lastActionWasExplore: Boolean = false,
    val lastReward: Float = 0f,
    val saveMessage: String = ""
)

class CityController(context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val filesDir = context.applicationContext.filesDir
    private val brainFile = File(filesDir, "cityai_brain.json")
    private val brainTmp = File(filesDir, "cityai_brain.json.tmp")
    private val brainBak = File(filesDir, "cityai_brain.json.bak")

    private val lock = Any()
    private val sim = CitySimulation(seed = System.currentTimeMillis())
    private val agent = CityAgent(
        stateSize = CitySimulation.STATE_SIZE,
        actionCount = CitySimulation.ACTION_COUNT,
        hiddenSize = 48,
        featureNames = CitySimulation.FEATURE_NAMES,
        actionNames = CitySimulation.ACTION_NAMES,
        simContractVersion = CitySimulation.SIM_CONTRACT_VERSION,
        seed = System.currentTimeMillis() xor 0x5A5A5AL
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var speed: SimSpeed = SimSpeed.X1
    private var learningEnabled: Boolean = true
    private var lastActionLabel = "Aguardando 1ª decisão"
    private var lastActionIcon = "🤖"
    private var lastActionWasExplore = false
    private var lastReward = 0f
    private var saveMessage = ""
    private var autoSaveCounter = 0

    private val _state: MutableStateFlow<AppUiState>
    val state: StateFlow<AppUiState>

    init {
        saveMessage = loadBrainWithBackup()
        _state = MutableStateFlow(buildUiStateLocked())
        state = _state.asStateFlow()
        startLoop()
    }

    private fun startLoop() {
        scope.launch {
            while (isActive) {
                val curSpeed: SimSpeed
                synchronized(lock) { curSpeed = speed }
                if (curSpeed.stepsPerTick <= 0) {
                    delay(curSpeed.delayMs)
                    continue
                }
                var needsSave = false
                synchronized(lock) {
                    repeat(curSpeed.stepsPerTick) {
                        val s = sim.currentState()
                        val mask = sim.actionMask()
                        val decision = agent.decide(s, mask, learningEnabled)
                        val step = sim.step(decision.actionIndex)
                        agent.observe(
                            state = s,
                            action = decision.actionIndex,
                            reward = step.reward,
                            nextState = step.nextState,
                            done = step.done,
                            nextMask = step.nextMask,
                            isRareEvent = step.isRareEvent,
                            learningEnabled = learningEnabled
                        )
                        val act = CityAction.entries[decision.actionIndex]
                        lastActionLabel = act.label
                        lastActionIcon = act.icon
                        lastActionWasExplore = decision.wasExploration
                        lastReward = step.reward
                        autoSaveCounter += 1
                        if (autoSaveCounter >= 40) {
                            autoSaveCounter = 0
                            needsSave = true
                        }
                    }
                    _state.value = buildUiStateLocked()
                }
                if (needsSave) saveBrain(silent = true)
                delay(curSpeed.delayMs)
            }
        }
    }

    fun setSpeed(newSpeed: SimSpeed) {
        synchronized(lock) {
            speed = newSpeed
            _state.value = buildUiStateLocked()
        }
    }

    fun setLearningEnabled(enabled: Boolean) {
        synchronized(lock) {
            learningEnabled = enabled
            saveMessage = if (enabled) "Aprendizado contínuo ATIVO" else "Pesos congelados (só inferência)"
            _state.value = buildUiStateLocked()
        }
    }

    fun triggerDisaster(type: DisasterType) {
        synchronized(lock) {
            sim.triggerDisaster(type)
            _state.value = buildUiStateLocked()
        }
    }

    fun newCityKeepBrain() {
        synchronized(lock) {
            sim.startNewGeneration(logEvent = true)
            saveMessage = "Nova cidade! Cérebro preservado."
            _state.value = buildUiStateLocked()
        }
    }

    fun resetBrainFromZero() {
        synchronized(lock) {
            agent.resetBrain()
            sim.startNewGeneration(logEvent = true)
            lastActionLabel = "Cérebro zerado"
            lastActionIcon = "👶"
            lastActionWasExplore = false
            lastReward = 0f
            saveMessage = "Novo cérebro bebê criado do zero!"
            if (brainFile.exists()) brainFile.delete()
            if (brainBak.exists()) brainBak.delete()
            if (brainTmp.exists()) brainTmp.delete()
            _state.value = buildUiStateLocked()
        }
    }

    fun exportBrainText(): String = synchronized(lock) {
        val gensJson = json.encodeToString(sim.snapshot().generations)
        agent.exportJson(gensJson)
    }

    fun importBrainText(raw: String): String {
        val msg: String
        synchronized(lock) {
            val res = agent.importJson(raw)
            if (res.success) {
                restoreGenerationsSafe(res.generationsJson)
                saveBrain(silent = true)
                lastActionLabel = "Cérebro importado"
                lastActionIcon = "🧬"
            }
            msg = res.message
            saveMessage = msg
            _state.value = buildUiStateLocked()
        }
        return msg
    }

    // Escrita atômica: grava em .tmp -> move atual para .bak -> renomeia .tmp para final
    fun saveBrain(silent: Boolean = false) {
        val raw = exportBrainText()
        try {
            brainTmp.writeText(raw)
            if (brainFile.exists()) {
                if (brainBak.exists()) brainBak.delete()
                brainFile.copyTo(brainBak, overwrite = true)
            }
            if (brainFile.exists()) brainFile.delete()
            val renamed = brainTmp.renameTo(brainFile)
            if (!renamed) {
                brainTmp.copyTo(brainFile, overwrite = true)
                brainTmp.delete()
            }
            if (!silent) {
                synchronized(lock) {
                    saveMessage = "Salvo com segurança (${agent.totalDecisions} decisões)!"
                    _state.value = buildUiStateLocked()
                }
            }
        } catch (_: Exception) {
            if (!silent) {
                synchronized(lock) {
                    saveMessage = "Erro ao salvar cérebro."
                    _state.value = buildUiStateLocked()
                }
            }
        }
    }

    private fun loadBrainWithBackup(): String {
        val candidates = listOf(brainFile, brainBak)
        for (file in candidates) {
            if (!file.exists()) continue
            try {
                val res = agent.importJson(file.readText())
                if (res.success) {
                    restoreGenerationsSafe(res.generationsJson)
                    return if (file == brainBak) "${res.message} (recuperado do backup)" else res.message
                }
            } catch (_: Exception) {
                // Tenta próximo candidato (.bak)
            }
        }
        return "IA nova iniciada do zero."
    }

    private fun restoreGenerationsSafe(rawJson: String) {
        try {
            val list = json.decodeFromString<List<GenerationRecord>>(rawJson)
            if (list.isNotEmpty()) sim.restoreGenerations(list)
        } catch (_: Exception) {
            // Sem histórico legado
        }
    }

    private fun buildUiStateLocked(): AppUiState = AppUiState(
        city = sim.snapshot(),
        brain = agent.snapshot(),
        speed = speed,
        learningEnabled = learningEnabled,
        lastActionLabel = lastActionLabel,
        lastActionIcon = lastActionIcon,
        lastActionWasExplore = lastActionWasExplore,
        lastReward = lastReward,
        saveMessage = saveMessage
    )

    fun shutdown() {
        saveBrain(silent = true)
        scope.cancel()
    }
}
