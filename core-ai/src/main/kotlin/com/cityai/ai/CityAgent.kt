package com.cityai.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.min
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
    val epsilon: Float,
    val avgReward: Float,
    val avgTdError: Float,
    val lastTdError: Float,
    val isSurprised: Boolean,
    val normalMemory: Int,
    val rareMemory: Int,
    val lastDecision: AgentDecision?
)

@Serializable
private data class SavedBrain(
    val weights: BrainWeights,
    val totalDecisions: Long,
    val totalTrainUpdates: Long,
    val epsilon: Float,
    val avgReward: Float,
    val avgTdError: Float
)

class CityAgent(
    val stateSize: Int = 40,
    val actionCount: Int = 16,
    hiddenSize: Int = 48,
    seed: Long = 101L
) {
    private val json = Json { ignoreUnknownKeys = true }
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
    private val gamma = 0.96f
    private val updatesPerStep = 4
    private val batchSize = 32
    private val targetSyncEvery = 80
    private val minEpsilon = 0.06f

    var totalDecisions: Long = 0L
        private set
    private var totalTrainUpdates: Long = 0L
    private var epsilon: Float = 0.95f
    private var avgReward: Float = 0f
    private var avgTdError: Float = 0f
    private var lastTdError: Float = 0f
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
            nStepQueue.addLast(
                PendingStep(state.copyOf(), action, reward, nextState.copyOf(), done, nextMask.copyOf(), isRareEvent)
            )
            if (nStepQueue.size >= nStep || done) {
                flushNStep(flushAll = done)
            }

            if (replay.normalSize >= 64) {
                var lastLoss = 0f
                repeat(updatesPerStep) {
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
                    lastLoss = online.trainBatch(bx, ba, bt, lr = 0.0025f)
                    totalTrainUpdates += 1
                }
                lastTdError = lastLoss
                avgTdError = avgTdError * 0.92f + lastLoss * 0.08f
                if ((lastLoss > 0.95f || isRareEvent) && bumpCooldown == 0 && totalDecisions > 200) {
                    epsilon = min(0.42f, epsilon + 0.04f)
                    bumpCooldown = 18
                }
            }

            if (totalDecisions % targetSyncEvery == 0L) {
                target.copyFrom(online)
            }
            epsilon = (epsilon * 0.9985f).coerceAtLeast(minEpsilon)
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
        totalDecisions < 120L || epsilon > 0.72f -> "Bebê / Curiosa"
        totalDecisions < 450L || epsilon > 0.35f -> "Aprendiz"
        avgReward < 0.35f -> "Estrategista"
        else -> "Veterana"
    }

    fun snapshot(): BrainSnapshot = BrainSnapshot(
        stageLabel = stageLabel(),
        totalDecisions = totalDecisions,
        totalTrainUpdates = totalTrainUpdates,
        epsilon = epsilon,
        avgReward = avgReward,
        avgTdError = avgTdError,
        lastTdError = lastTdError,
        isSurprised = lastTdError > 0.70f,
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
        epsilon = 0.95f
        avgReward = 0f
        avgTdError = 0f
        lastTdError = 0f
        bumpCooldown = 0
        lastDecision = null
    }

    fun exportJson(): String = json.encodeToString(
        SavedBrain(
            weights = online.exportWeights(),
            totalDecisions = totalDecisions,
            totalTrainUpdates = totalTrainUpdates,
            epsilon = epsilon,
            avgReward = avgReward,
            avgTdError = avgTdError
        )
    )

    fun importJson(raw: String): Boolean {
        return try {
            val saved = json.decodeFromString<SavedBrain>(raw)
            if (!online.importWeights(saved.weights)) return false
            target.copyFrom(online)
            totalDecisions = saved.totalDecisions
            totalTrainUpdates = saved.totalTrainUpdates
            epsilon = saved.epsilon.coerceIn(minEpsilon, 0.95f)
            avgReward = if (saved.avgReward.isFinite()) saved.avgReward else 0f
            avgTdError = if (saved.avgTdError.isFinite()) saved.avgTdError else 0f
            true
        } catch (_: Exception) {
            false
        }
    }
}
