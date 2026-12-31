package com.cityai.ai

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

@Serializable
data class BrainWeights(
    val inputSize: Int,
    val hiddenSize: Int,
    val outputSize: Int,
    val w1: FloatArray,
    val b1: FloatArray,
    val wv: FloatArray,
    val bv: Float,
    val wa: FloatArray,
    val ba: FloatArray
)

class DuelingDqnNetwork(
    val inputSize: Int,
    val hiddenSize: Int,
    val outputSize: Int,
    seed: Long = 11L
) {
    private val rng = Random(seed)

    var w1 = FloatArray(inputSize * hiddenSize)
    var b1 = FloatArray(hiddenSize)
    var wv = FloatArray(hiddenSize)
    var bv = 0f
    var wa = FloatArray(hiddenSize * outputSize)
    var ba = FloatArray(outputSize)

    private var mW1 = FloatArray(w1.size); private var vW1 = FloatArray(w1.size)
    private var mB1 = FloatArray(b1.size); private var vB1 = FloatArray(b1.size)
    private var mWv = FloatArray(wv.size); private var vWv = FloatArray(wv.size)
    private var mBv = 0f; private var vBv = 0f
    private var mWa = FloatArray(wa.size); private var vWa = FloatArray(wa.size)
    private var mBa = FloatArray(ba.size); private var vBa = FloatArray(ba.size)
    private var adamStep = 0

    private val gW1 = FloatArray(w1.size)
    private val gB1 = FloatArray(b1.size)
    private val gWv = FloatArray(wv.size)
    private var gBv = 0f
    private val gWa = FloatArray(wa.size)
    private val gBa = FloatArray(ba.size)

    init {
        resetWeights(seed)
    }

    fun resetWeights(newSeed: Long = rng.nextLong()) {
        val r = Random(newSeed)
        val scale1 = sqrt(2.0 / inputSize).toFloat()
        val scale2 = sqrt(1.0 / hiddenSize).toFloat()
        for (i in w1.indices) w1[i] = gaussian(r) * scale1
        b1.fill(0f)
        for (i in wv.indices) wv[i] = gaussian(r) * scale2
        bv = 0f
        for (i in wa.indices) wa[i] = gaussian(r) * scale2
        ba.fill(0f)
        resetOptimizer()
    }

    private fun resetOptimizer() {
        mW1.fill(0f); vW1.fill(0f)
        mB1.fill(0f); vB1.fill(0f)
        mWv.fill(0f); vWv.fill(0f)
        mBv = 0f; vBv = 0f
        mWa.fill(0f); vWa.fill(0f)
        mBa.fill(0f); vBa.fill(0f)
        adamStep = 0
    }

    fun copyFrom(other: DuelingDqnNetwork) {
        other.w1.copyInto(w1)
        other.b1.copyInto(b1)
        other.wv.copyInto(wv)
        bv = other.bv
        other.wa.copyInto(wa)
        other.ba.copyInto(ba)
    }

    // Atualização suave do alvo (evita saltos bruscos de TD-Error!)
    fun polyakUpdateFrom(source: DuelingDqnNetwork, tau: Float) {
        val inv = 1f - tau
        for (i in w1.indices) w1[i] = inv * w1[i] + tau * source.w1[i]
        for (i in b1.indices) b1[i] = inv * b1[i] + tau * source.b1[i]
        for (i in wv.indices) wv[i] = inv * wv[i] + tau * source.wv[i]
        bv = inv * bv + tau * source.bv
        for (i in wa.indices) wa[i] = inv * wa[i] + tau * source.wa[i]
        for (i in ba.indices) ba[i] = inv * ba[i] + tau * source.ba[i]
    }

    // Combate à perda de plasticidade em aprendizado contínuo infinito
    fun shrinkAndPerturb(keep: Float = 0.992f, noiseScale: Float = 0.008f, seed: Long = rng.nextLong()) {
        val r = Random(seed)
        val s1 = sqrt(2.0 / inputSize).toFloat() * noiseScale
        val s2 = sqrt(1.0 / hiddenSize).toFloat() * noiseScale
        for (i in w1.indices) w1[i] = w1[i] * keep + gaussian(r) * s1
        for (i in b1.indices) b1[i] = b1[i] * keep
        for (i in wv.indices) wv[i] = wv[i] * keep + gaussian(r) * s2
        bv *= keep
        for (i in wa.indices) wa[i] = wa[i] * keep + gaussian(r) * s2
        for (i in ba.indices) ba[i] = ba[i] * keep
    }

    fun exportWeights(): BrainWeights = BrainWeights(
        inputSize = inputSize,
        hiddenSize = hiddenSize,
        outputSize = outputSize,
        w1 = w1.copyOf(),
        b1 = b1.copyOf(),
        wv = wv.copyOf(),
        bv = bv,
        wa = wa.copyOf(),
        ba = ba.copyOf()
    )

    // Migração segura com Zero-Padding e mapeamento por nome de features/ações!
    fun importWeightsWithMigration(
        w: BrainWeights,
        oldFeatures: List<String>?,
        newFeatures: List<String>,
        oldActions: List<String>?,
        newActions: List<String>
    ): Boolean {
        if (w.hiddenSize != hiddenSize) return false
        if (w.w1.size != w.inputSize * w.hiddenSize || w.b1.size != w.hiddenSize ||
            w.wv.size != w.hiddenSize || w.wa.size != w.hiddenSize * w.outputSize || w.ba.size != w.outputSize
        ) return false
        if (!w.bv.isFinite() || w.w1.any { !it.isFinite() } || w.b1.any { !it.isFinite() } ||
            w.wv.any { !it.isFinite() } || w.wa.any { !it.isFinite() } || w.ba.any { !it.isFinite() }
        ) return false

        // Inicializa entradas novas com 0f (Zero-Pad preserva a função exata antiga!)
        val nextW1 = FloatArray(inputSize * hiddenSize)
        if (oldFeatures != null && oldFeatures.size == w.inputSize && newFeatures.size == inputSize) {
            val newIndexMap = newFeatures.withIndex().associate { it.value to it.index }
            for (oldI in oldFeatures.indices) {
                val targetI = newIndexMap[oldFeatures[oldI]] ?: continue
                for (j in 0 until hiddenSize) nextW1[targetI * hiddenSize + j] = w.w1[oldI * hiddenSize + j]
            }
        } else {
            val copyIn = minOf(w.inputSize, inputSize)
            for (i in 0 until copyIn) {
                for (j in 0 until hiddenSize) nextW1[i * hiddenSize + j] = w.w1[i * hiddenSize + j]
            }
        }

        val nextWa = FloatArray(hiddenSize * outputSize)
        val nextBa = FloatArray(outputSize)
        if (oldActions != null && oldActions.size == w.outputSize && newActions.size == outputSize) {
            val newActMap = newActions.withIndex().associate { it.value to it.index }
            for (oldO in oldActions.indices) {
                val targetO = newActMap[oldActions[oldO]] ?: continue
                nextBa[targetO] = w.ba[oldO]
                for (j in 0 until hiddenSize) nextWa[j * outputSize + targetO] = w.wa[j * w.outputSize + oldO]
            }
        } else {
            val copyOut = minOf(w.outputSize, outputSize)
            for (o in 0 until copyOut) {
                nextBa[o] = w.ba[o]
                for (j in 0 until hiddenSize) nextWa[j * outputSize + o] = w.wa[j * w.outputSize + o]
            }
        }

        nextW1.copyInto(w1)
        w.b1.copyInto(b1)
        w.wv.copyInto(wv)
        bv = w.bv
        nextWa.copyInto(wa)
        nextBa.copyInto(ba)
        resetOptimizer()
        return true
    }

    fun forward(x: FloatArray): FloatArray {
        val z1 = FloatArray(hiddenSize)
        val h = FloatArray(hiddenSize)
        val q = FloatArray(outputSize)
        forwardInternal(x, z1, h, FloatArray(outputSize), q)
        return q
    }

    private fun forwardInternal(
        x: FloatArray,
        z1: FloatArray,
        h: FloatArray,
        adv: FloatArray,
        qOut: FloatArray
    ): Float {
        for (j in 0 until hiddenSize) {
            var sum = b1[j]
            for (i in 0 until inputSize) sum += x[i] * w1[i * hiddenSize + j]
            z1[j] = sum
            h[j] = if (sum > 0f) sum else 0.05f * sum
        }
        var value = bv
        for (j in 0 until hiddenSize) value += h[j] * wv[j]
        var advSum = 0f
        for (o in 0 until outputSize) {
            var sum = ba[o]
            for (j in 0 until hiddenSize) sum += h[j] * wa[j * outputSize + o]
            adv[o] = sum
            advSum += sum
        }
        val advMean = advSum / outputSize
        for (o in 0 until outputSize) qOut[o] = value + (adv[o] - advMean)
        return value
    }

    data class SingleGrad(
        val loss: Double,
        val gW1: FloatArray,
        val gB1: FloatArray,
        val gWv: FloatArray,
        val gBv: Float,
        val gWa: FloatArray,
        val gBa: FloatArray
    )

    fun singleMseLossAndGrads(x: FloatArray, action: Int, target: Float): SingleGrad {
        val z1 = FloatArray(hiddenSize)
        val h = FloatArray(hiddenSize)
        val adv = FloatArray(outputSize)
        val q = FloatArray(outputSize)
        forwardInternal(x, z1, h, adv, q)
        val err = q[action] - target
        val loss = 0.5 * err * err

        val dQ = FloatArray(outputSize)
        dQ[action] = err
        val dV = err
        val dQMean = dV / outputSize
        val dA = FloatArray(outputSize) { dQ[it] - dQMean }

        val lwv = FloatArray(hiddenSize) { h[it] * dV }
        val lwa = FloatArray(hiddenSize * outputSize)
        for (j in 0 until hiddenSize) {
            val row = j * outputSize
            for (o in 0 until outputSize) lwa[row + o] = h[j] * dA[o]
        }
        val lba = dA.copyOf()
        val lw1 = FloatArray(inputSize * hiddenSize)
        val lb1 = FloatArray(hiddenSize)
        for (j in 0 until hiddenSize) {
            var dh = wv[j] * dV
            val row = j * outputSize
            for (o in 0 until outputSize) dh += wa[row + o] * dA[o]
            val dz = dh * if (z1[j] > 0f) 1f else 0.05f
            lb1[j] = dz
            for (i in 0 until inputSize) lw1[i * hiddenSize + j] = x[i] * dz
        }
        return SingleGrad(loss, lw1, lb1, lwv, dV, lwa, lba)
    }

    fun trainBatch(
        states: Array<FloatArray>,
        actions: IntArray,
        targets: FloatArray,
        lr: Float = 0.002f,
        weightDecay: Float = 0.0001f
    ): Float {
        val batchSize = states.size
        if (batchSize == 0) return 0f
        gW1.fill(0f); gB1.fill(0f)
        gWv.fill(0f); gBv = 0f
        gWa.fill(0f); gBa.fill(0f)

        val z1 = FloatArray(hiddenSize)
        val h = FloatArray(hiddenSize)
        val adv = FloatArray(outputSize)
        val q = FloatArray(outputSize)
        val dA = FloatArray(outputSize)
        val invB = 1f / batchSize
        var tdAbsSum = 0f

        for (b in 0 until batchSize) {
            val x = states[b]
            val act = actions[b]
            forwardInternal(x, z1, h, adv, q)
            val err = q[act] - targets[b]
            tdAbsSum += abs(err)
            val gradSel = err.coerceIn(-1f, 1f) * invB
            val dV = gradSel
            val dQMean = dV / outputSize
            for (o in 0 until outputSize) dA[o] = (if (o == act) gradSel else 0f) - dQMean

            gBv += dV
            for (o in 0 until outputSize) gBa[o] += dA[o]
            for (j in 0 until hiddenSize) {
                gWv[j] += h[j] * dV
                val row = j * outputSize
                var dh = wv[j] * dV
                for (o in 0 until outputSize) {
                    val w = wa[row + o]
                    gWa[row + o] += h[j] * dA[o]
                    dh += w * dA[o]
                }
                val dz = dh * if (z1[j] > 0f) 1f else 0.05f
                gB1[j] += dz
                for (i in 0 until inputSize) gW1[i * hiddenSize + j] += x[i] * dz
            }
        }

        var normSq = (gBv * gBv).toDouble()
        for (v in gW1) normSq += v * v
        for (v in gB1) normSq += v * v
        for (v in gWv) normSq += v * v
        for (v in gWa) normSq += v * v
        for (v in gBa) normSq += v * v
        val norm = sqrt(normSq).toFloat()
        if (!norm.isFinite()) return 0f
        val clip = if (norm > 4f) 4f / norm else 1f

        adamStep += 1
        val b1c = 0.9f
        val b2c = 0.999f
        val eps = 1e-8f
        val bc1 = max(1e-6f, 1f - b1c.pow(adamStep))
        val bc2 = max(1e-6f, 1f - b2c.pow(adamStep))

        adamArray(w1, gW1, mW1, vW1, clip, lr, b1c, b2c, bc1, bc2, eps, weightDecay)
        adamArray(b1, gB1, mB1, vB1, clip, lr, b1c, b2c, bc1, bc2, eps, 0f)
        adamArray(wv, gWv, mWv, vWv, clip, lr, b1c, b2c, bc1, bc2, eps, weightDecay)
        adamArray(wa, gWa, mWa, vWa, clip, lr, b1c, b2c, bc1, bc2, eps, weightDecay)
        adamArray(ba, gBa, mBa, vBa, clip, lr, b1c, b2c, bc1, bc2, eps, 0f)
        val gb = gBv * clip
        mBv = b1c * mBv + (1f - b1c) * gb
        vBv = b2c * vBv + (1f - b2c) * gb * gb
        val nextBv = bv - lr * (mBv / bc1) / (sqrt(vBv / bc2) + eps)
        if (nextBv.isFinite()) bv = nextBv

        return tdAbsSum * invB
    }

    private fun adamArray(
        p: FloatArray, g: FloatArray, m: FloatArray, v: FloatArray,
        clip: Float, lr: Float, b1: Float, b2: Float, bc1: Float, bc2: Float, eps: Float, wd: Float
    ) {
        val decay = 1f - lr * wd
        for (i in p.indices) {
            val gi = g[i] * clip
            m[i] = b1 * m[i] + (1f - b1) * gi
            v[i] = b2 * v[i] + (1f - b2) * gi * gi
            val updated = p[i] * decay - lr * (m[i] / bc1) / (sqrt(v[i] / bc2) + eps)
            if (updated.isFinite()) p[i] = updated
        }
    }

    private fun gaussian(r: Random): Float {
        var u1 = r.nextDouble()
        if (u1 < 1e-7) u1 = 1e-7
        val u2 = r.nextDouble()
        return (sqrt(-2.0 * ln(u1)) * cos(2.0 * Math.PI * u2)).toFloat()
    }
}
