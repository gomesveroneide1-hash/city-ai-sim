package com.cityai.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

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
                val diff = abs(num - ana[i])
                if (diff > maxErr) maxErr = diff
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
        val numBv = (lbp - lbm) / (2.0 * eps)
        maxErr = maxOf(maxErr, abs(numBv - grad.gBv))

        assertTrue("Erro de gradiente muito alto: $maxErr", maxErr < 1e-3)
    }

    @Test
    fun noNaNUnderExtremeInputsAndRoundtripSaveWorks() {
        val agent = CityAgent(stateSize = 40, actionCount = 16, hiddenSize = 24, seed = 5L)
        val rng = Random(123L)
        val mask = BooleanArray(16) { true }
        repeat(120) {
            val s = FloatArray(40) { (rng.nextFloat() * 4f - 2f) }
            val s2 = FloatArray(40) { (rng.nextFloat() * 4f - 2f) }
            val d = agent.decide(s, mask, learningEnabled = true)
            val snap = agent.observe(s, d.actionIndex, rng.nextFloat() * 6f - 3f, s2, it % 40 == 39, mask, it % 10 == 0)
            assertTrue(snap.epsilon.isFinite())
            assertTrue(snap.avgTdError.isFinite())
        }
        val exported = agent.exportJson()
        val copy = CityAgent(stateSize = 40, actionCount = 16, hiddenSize = 24, seed = 999L)
        assertTrue(copy.importJson(exported))
        assertEquals(agent.totalDecisions, copy.totalDecisions)
        val probe = FloatArray(40) { 0.25f }
        assertEquals(
            agent.decide(probe, mask, learningEnabled = false).topActions.first().qValue,
            copy.decide(probe, mask, learningEnabled = false).topActions.first().qValue,
            1e-5f
        )
    }
}
