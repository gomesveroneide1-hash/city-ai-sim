package com.cityai.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

@Serializable
private data class LegacyTestSaveV1(
    val weights: BrainWeights,
    val totalDecisions: Long,
    val totalTrainUpdates: Long,
    val epsilon: Float,
    val avgReward: Float,
    val avgTdError: Float
)

class CityAgentTest {
    @Test
    fun gradientCheckPasses() {
        val net = DuelingDqnNetwork(inputSize = 6, hiddenSize = 8, outputSize = 4, seed = 7L)
        val rng = Random(99L)
        val x = FloatArray(6) { rng.nextFloat() * 2f - 1f }
        val action = 2
        val target = 0.7f
        val grad = net.singleMseLossAndGrads(x, action, target)
        val eps = 5e-3f
        var maxErr = 0.0

        fun checkArray(arr: FloatArray, ana: FloatArray) {
            for (i in arr.indices) {
                val orig = arr[i]
                arr[i] = orig + eps
                val lp = net.singleMseLossAndGrads(x, action, target).loss
                arr[i] = orig - eps
                val lm = net.singleMseLossAndGrads(x, action, target).loss
                arr[i] = orig
                val num = (lp - lm) / (2.0 * eps)
                maxErr = maxOf(maxErr, abs(num - ana[i]))
            }
        }

        checkArray(net.w1, grad.gW1)
        checkArray(net.b1, grad.gB1)
        checkArray(net.wv, grad.gWv)
        checkArray(net.wa, grad.gWa)
        checkArray(net.ba, grad.gBa)
        val origBv = net.bv
        net.bv = origBv + eps
        val lbp = net.singleMseLossAndGrads(x, action, target).loss
        net.bv = origBv - eps
        val lbm = net.singleMseLossAndGrads(x, action, target).loss
        net.bv = origBv
        maxErr = maxOf(maxErr, abs(((lbp - lbm) / (2.0 * eps)) - grad.gBv))
        assertTrue("Erro de gradiente muito alto: $maxErr", maxErr < 1e-3)
    }

    @Test
    fun noNaNAndPolyakAndShrinkPerturbWork() {
        val netA = DuelingDqnNetwork(10, 12, 4, seed = 1L)
        val netB = DuelingDqnNetwork(10, 12, 4, seed = 2L)
        val before = netA.w1[0]
        netA.polyakUpdateFrom(netB, tau = 0.1f)
        assertTrue(abs(netA.w1[0] - (0.9f * before + 0.1f * netB.w1[0])) < 1e-5f)
        val beforeShrink = netA.w1[0]
        netA.shrinkAndPerturb(keep = 0.99f, noiseScale = 0.005f, seed = 3L)
        assertTrue(netA.w1[0] != beforeShrink && netA.w1[0].isFinite())

        val agent = CityAgent(stateSize = 43, actionCount = 16, hiddenSize = 24, seed = 5L)
        val rng = Random(123L)
        val mask = BooleanArray(16) { true }
        repeat(260) {
            val s = FloatArray(43) { rng.nextFloat() * 4f - 2f }
            val s2 = FloatArray(43) { rng.nextFloat() * 4f - 2f }
            val d = agent.decide(s, mask, learningEnabled = true)
            val snap = agent.observe(s, d.actionIndex, rng.nextFloat() * 3f - 1.5f, s2, it % 50 == 49, mask, it % 12 == 0)
            assertTrue(snap.epsilon.isFinite() && snap.avgTdError.isFinite())
        }
        assertTrue(agent.snapshot().plasticityResets >= 1)
    }

    @Test
    fun migratesLegacyV1BrainToV2WithZeroPad() {
        val oldNet = DuelingDqnNetwork(inputSize = 40, hiddenSize = 48, outputSize = 16, seed = 21L)
        val probeOld = FloatArray(40) { (it % 7) * 0.1f }
        val expectedQ = oldNet.forward(probeOld)

        val json = Json { encodeDefaults = true }
        val rawV1 = json.encodeToString(
            LegacyTestSaveV1(oldNet.exportWeights(), 1294L, 4916L, 0.41f, 1.49f, 1.64f)
        )

        val v2Agent = CityAgent(stateSize = 43, actionCount = 16, hiddenSize = 48, seed = 99L)
        val result = v2Agent.importJson(rawV1)
        assertTrue(result.success)
        assertEquals(1, result.migratedFromVersion)
        assertEquals(1294L, v2Agent.totalDecisions)

        val probeNew = FloatArray(43) { if (it < 40) probeOld[it] else 0f }
        val actualQ = v2Agent.decide(probeNew, BooleanArray(16) { true }, learningEnabled = false).topActions.first().qValue
        val maxOldQ = expectedQ.maxOrNull() ?: 0f
        assertEquals(maxOldQ, actualQ, 1e-4f)
    }
}
