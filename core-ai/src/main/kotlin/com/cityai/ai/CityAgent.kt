package com.cityai.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

data class ActionEvaluation(
    val actionIndex: Int,
    val qValue: Float
)

data class AgentDecision(
    val actionIndex: Int,
    val wasExploration: Boolean,
    val topActions: List<ActionEvaluation>
)

data class BrainSnapshot(
    val stageLabel: String,
    val totalDecisions: Long,
    val totalTrainUpdates: Long,
    val plasticityResets: Int,
    val epsilon: Float,
    val avgReward: Float,
    val avgTdError: Float,
    val lastTdError: Float,
    val isSurprised: Boolean,
    val normalMemory: Int,
    val rareMemory: Int,
    val lastDecision: AgentDecision?
)

data class ImportResult(
    val success: Boolean,
    val migratedFromVersion: Int,
    val generationsJson: String,
    val message: String
)

@Serializable
private data class SavedBrainV2(
    val schemaVersion: Int = 2,
    val simContractVersion: Int = 2,
    val featureNames: List<String> = emptyList(),
    val actionNames: List<String> = emptyList(),
    val weights: BrainWeights,
    val totalDecisions: Long = 0L,
    val totalTrainUpdates: Long = 0L,
    val plasticityResets: Int = 0,
    val epsilon: Float = 0.95f,
    val avgReward: Float = 0f,
    val avgTdError: Float = 0f,
    val returnMean: Float = 0f,
    val returnVar: Float = 1f,
    val generationsJson: String = "[]"
)

@Serializable
private data class LegacySavedBrainV1(
    val weights: BrainWeights,
    val totalDecisions: Long = 0L,
    val totalTrainUpdates: Long = 0L,
    val epsilon: Float = 0.95f,
    val avgReward: Float = 0f,
    val avgTdError: Float = 0f
)

class CityAgent(
    val stateSize: Int = 43,
    val actionCount: Int = 16,
    hiddenSize: Int = 48,
    val featureNames: List<String> = List(stateSize) { "f_$it" },
    val actionNames: List<String> = List(actionCount) { "a_$it" },
    private val simContractVersion: Int = 2,
    seed: Long = 101L
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val rng = Random(seed)
    private val online = DuelingDqnNetwork(stateSize, hiddenSize, actionCount, seed)
    private val target = DuelingDqnNetwork(stateSize, hiddenSize, actionCount, seed)
    private val replay = ReplayBuffer()

    private class PendingStep(
        val state: FloatArray,
        val action: Int,
        val reward: Float,
        val nextState: FloatArray,
        val done: Boolean,
        val nextMask: BooleanArray,
        val isRare: Boolean
    )

    private val nStepQueue = ArrayDeque<PendingStep>()
    private val nStep = 3
    private val gamma = 0.94f
    private val batchSize = 32
    private val polyakTau = 0.025f
    private val minEpsilon = 0.06f

    var totalDecisions: Long = 0L
        private set
    private var totalTrainUpdates: Long = 0L
    private var plasticityResets: Int = 0
    private var epsilon: Float = 0.95f
    private var avgReward: Float = 0f
    private var avgTdError: Float = 0f
    private var lastTdError: Float = 0f
    private var returnMean: Float = 0f
    private var returnVar: Float = 1f
    private var bumpCooldown: Int = 0
    private var lastDecision: AgentDecision? = null

    init {
        target.copyFrom(online)
    }

    fun decide(state: FloatArray, validMask: BooleanArray, learningEnabled: Boolean = true): AgentDecision {
        val qValues = online.forward(state)
        val validIndices = ArrayList<Int>(actionCount)
        for (i in 0 until actionCount) {
            if (i < validMask.size && validMask[i]) validIndices.add(i)
        }
        if (validIndices.isEmpty()) validIndices.add(0)

        val topActions = validIndices
            .map { ActionEvaluation(it, qValues[it]) }
            .sortedByDescending { it.qValue }
            .take(3)

        val explore = learningEnabled && rng.nextFloat() < epsilon
        val chosen = if (explore) {
            validIndices[rng.nextInt(validIndices.size)]
        } else {
            topActions.first().actionIndex
        }

        val decision = AgentDecision(chosen, explore, topActions)
        lastDecision = decision
        return decision
    }

    fun observe(
        state: FloatArray,
        action: Int,
        reward: Float,
        nextState: FloatArray,
        done: Boolean,
        nextMask: BooleanArray,
        isRareEvent: Boolean,
        learningEnabled: Boolean = true
    ): BrainSnapshot {
        totalDecisions += 1
        avgReward = avgReward * 0.96f + reward * 0.04f
        if (bumpCooldown > 0) bumpCooldown -= 1

        if (learningEnabled) {
            // Normalização móvel leve estilo PopArt para telemetria/estabilidade
            val delta = reward - returnMean
            returnMean += 0.005f * delta
            returnVar = (0.995f * returnVar + 0.005f * delta * delta).coerceIn(0.15f, 4.0f)
            val normReward = reward / sqrt(returnVar).coerceIn(0.8f, 2.0f)

            nStepQueue.addLast(
                PendingStep(state.copyOf(), action, normReward, nextState.copyOf(), done, nextMask.copyOf(), isRareEvent)
            )
            if (nStepQueue.size >= nStep || done) {
                flushNStep(flushAll = done)
            }

            if (replay.normalSize >= 64) {
                // UTD adaptativo: 4 no início para aprender rápido ao vivo, depois 2 (economiza bateria e reduz churn!)
                val updates = if (totalDecisions < 350L) 4 else 2
                var lastLoss = 0f
                repeat(updates) {
                    val batch = replay.sample(batchSize, rng)
                    val bx = Array(batch.size) { batch[it].state }
                    val ba = IntArray(batch.size) { batch[it].action }
                    val bt = FloatArray(batch.size)
                    for (i in batch.indices) {
                        val tr = batch[i]
                        if (tr.done) {
                            bt[i] = tr.reward
                        } else {
                            val qOnline = online.forward(tr.nextState)
                            var bestA = 0
                            var bestQ = -1e9f
                            for (a in 0 until actionCount) {
                                if (tr.nextMask[a] && qOnline[a] > bestQ) {
                                    bestQ = qOnline[a]
                                    bestA = a
                                }
                            }
                            if (bestQ < -1e8f) bestQ = 0f
                            val qTarget = target.forward(tr.nextState)[bestA]
                            bt[i] = tr.reward + tr.discount * qTarget
                        }
                    }
                    lastLoss = online.trainBatch(bx, ba, bt, lr = 0.002f, weightDecay = 0.0001f)
                    target.polyakUpdateFrom(online, polyakTau)
                    totalTrainUpdates += 1
                }
                lastTdError = lastLoss
                avgTdError = avgTdError * 0.92f + lastLoss * 0.08f
                // Bump só em surpresas muito fortes (não prende mais em 41%!)
                if (lastLoss > 2.4f && bumpCooldown == 0 && totalDecisions > 250L) {
                    epsilon = min(0.32f, epsilon + 0.025f)
                    bumpCooldown = 45
                }
            }

            // Shrink & Perturb periódico (combate perda de plasticidade em ML contínuo!)
            if (totalDecisions > 0L && totalDecisions % 250L == 0L) {
                online.shrinkAndPerturb(keep = 0.992f, noiseScale = 0.008f, seed = rng.nextLong())
                plasticityResets += 1
            }

            epsilon = (epsilon * 0.9975f).coerceAtLeast(minEpsilon)
        }

        return snapshot()
    }

    private fun flushNStep(flushAll: Boolean) {
        while (nStepQueue.isNotEmpty()) {
            var g = 0f
            var disc = 1f
            var last = nStepQueue.first()
            var anyRare = false
            for (item in nStepQueue) {
                g += disc * item.reward
                disc *= gamma
                last = item
                anyRare = anyRare || item.isRare
                if (item.done) break
            }
            val first = nStepQueue.removeFirst()
            replay.add(
                Transition(first.state, first.action, g, last.nextState, last.done, last.nextMask, disc),
                isRare = anyRare
            )
            if (!flushAll) break
        }
    }

    fun stageLabel(): String = when {
        totalDecisions < 100L || epsilon > 0.68f -> "Bebê / Curiosa"
        totalDecisions < 380L || epsilon > 0.28f -> "Aprendiz"
        totalDecisions < 850L || epsilon > 0.14f || avgReward < 0.22f -> "Estrategista"
        else -> "Veterana"
    }

    fun snapshot(): BrainSnapshot = BrainSnapshot(
        stageLabel = stageLabel(),
        totalDecisions = totalDecisions,
        totalTrainUpdates = totalTrainUpdates,
        plasticityResets = plasticityResets,
        epsilon = epsilon,
        avgReward = avgReward,
        avgTdError = avgTdError,
        lastTdError = lastTdError,
        isSurprised = lastTdError > 0.95f,
        normalMemory = replay.normalSize,
        rareMemory = replay.rareSize,
        lastDecision = lastDecision
    )

    fun resetBrain() {
        online.resetWeights(rng.nextLong())
        target.copyFrom(online)
        replay.clear()
        nStepQueue.clear()
        totalDecisions = 0L
        totalTrainUpdates = 0L
        plasticityResets = 0
        epsilon = 0.95f
        avgReward = 0f
        avgTdError = 0f
        lastTdError = 0f
        returnMean = 0f
        returnVar = 1f
        bumpCooldown = 0
        lastDecision = null
    }

    fun exportJson(generationsJson: String = "[]"): String = json.encodeToString(
        SavedBrainV2(
            schemaVersion = 2,
            simContractVersion = simContractVersion,
            featureNames = featureNames,
            actionNames = actionNames,
            weights = online.exportWeights(),
            totalDecisions = totalDecisions,
            totalTrainUpdates = totalTrainUpdates,
            plasticityResets = plasticityResets,
            epsilon = epsilon,
            avgReward = avgReward,
            avgTdError = avgTdError,
            returnMean = returnMean,
            returnVar = returnVar,
            generationsJson = generationsJson
        )
    )

    fun importJson(raw: String): ImportResult {
        // 1) Tenta carregar formato oficial v2
        if (raw.contains("\"schemaVersion\"")) {
            try {
                val saved = json.decodeFromString<SavedBrainV2>(raw)
                val ok = online.importWeightsWithMigration(
                    w = saved.weights,
                    oldFeatures = saved.featureNames.ifEmpty { null },
                    newFeatures = featureNames,
                    oldActions = saved.actionNames.ifEmpty { null },
                    newActions = actionNames
                )
                if (!ok) {
                    return ImportResult(false, saved.schemaVersion, "[]", "Dimensão de rede incompatível.")
                }
                target.copyFrom(online)
                totalDecisions = saved.totalDecisions
                totalTrainUpdates = saved.totalTrainUpdates
                plasticityResets = saved.plasticityResets
                epsilon = saved.epsilon.coerceIn(minEpsilon, 0.95f)
                avgReward = if (saved.avgReward.isFinite()) saved.avgReward else 0f
                avgTdError = if (saved.avgTdError.isFinite()) saved.avgTdError else 0f
                returnMean = if (saved.returnMean.isFinite()) saved.returnMean else 0f
                returnVar = if (saved.returnVar.isFinite()) saved.returnVar.coerceIn(0.15f, 4.0f) else 1f
                val migrated = saved.weights.inputSize != stateSize || saved.simContractVersion != simContractVersion
                if (migrated) epsilon = maxOf(epsilon, 0.22f)
                val msg = if (migrated) {
                    "Cérebro v${saved.schemaVersion} migrado (${saved.weights.inputSize}→$stateSize)!"
                } else {
                    "Cérebro carregado (${totalDecisions} decisões)!"
                }
                return ImportResult(true, if (migrated) saved.schemaVersion else 2, saved.generationsJson, msg)
            } catch (_: Exception) {
                return ImportResult(false, 2, "[]", "Arquivo v2 corrompido ou inválido.")
            }
        }

        // 2) Fallback: migração automática de cérebro legado v1 (v0.2.0: 40 entradas -> 43 Zero-Pad!)
        return try {
            val legacy = json.decodeFromString<LegacySavedBrainV1>(raw)
            val ok = online.importWeightsWithMigration(
                w = legacy.weights,
                oldFeatures = null,
                newFeatures = featureNames,
                oldActions = null,
                newActions = actionNames
            )
            if (!ok) {
                return ImportResult(false, 1, "[]", "Cérebro legado incompatível.")
            }
            target.copyFrom(online)
            totalDecisions = legacy.totalDecisions
            totalTrainUpdates = legacy.totalTrainUpdates
            plasticityResets = 0
            epsilon = maxOf(legacy.epsilon.coerceIn(minEpsilon, 0.95f), 0.24f)
            avgReward = if (legacy.avgReward.isFinite()) legacy.avgReward else 0f
            avgTdError = if (legacy.avgTdError.isFinite()) legacy.avgTdError else 0f
            ImportResult(
                success = true,
                migratedFromVersion = 1,
                generationsJson = "[]",
                message = "Cérebro v0.2.0 migrado com Zero-Pad (${legacy.weights.inputSize}→$stateSize)!"
            )
        } catch (_: Exception) {
            ImportResult(false, 0, "[]", "Arquivo JSON não reconhecido.")
        }
    }
}
