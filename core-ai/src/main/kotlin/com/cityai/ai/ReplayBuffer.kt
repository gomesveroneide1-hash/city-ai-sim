package com.cityai.ai

import kotlin.math.min
import kotlin.random.Random

class Transition(
    val state: FloatArray,
    val action: Int,
    val reward: Float,
    val nextState: FloatArray,
    val done: Boolean,
    val nextMask: BooleanArray,
    val discount: Float
)

// Buffer duplo estratificado: mantém memórias recentes + crises raras (desastres/revoltas)
class ReplayBuffer(
    private val normalCapacity: Int = 4000,
    private val rareCapacity: Int = 1500
) {
    private val normal = ArrayList<Transition>(normalCapacity)
    private val rare = ArrayList<Transition>(rareCapacity)
    private var normalCursor = 0
    private var rareCursor = 0

    val normalSize: Int get() = normal.size
    val rareSize: Int get() = rare.size

    fun add(transition: Transition, isRare: Boolean) {
        if (normal.size < normalCapacity) {
            normal.add(transition)
        } else {
            normal[normalCursor] = transition
            normalCursor = (normalCursor + 1) % normalCapacity
        }
        if (isRare) {
            if (rare.size < rareCapacity) {
                rare.add(transition)
            } else {
                rare[rareCursor] = transition
                rareCursor = (rareCursor + 1) % rareCapacity
            }
        }
    }

    fun sample(batchSize: Int, rng: Random): List<Transition> {
        val result = ArrayList<Transition>(batchSize)
        val rareTake = min(rare.size, batchSize / 4)
        val normalTake = batchSize - rareTake
        repeat(rareTake) {
            result.add(rare[rng.nextInt(rare.size)])
        }
        repeat(normalTake) {
            result.add(normal[rng.nextInt(normal.size)])
        }
        return result
    }

    fun clear() {
        normal.clear()
        rare.clear()
        normalCursor = 0
        rareCursor = 0
    }
}
