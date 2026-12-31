package com.cityai.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CitySimulationTest {
    @Test
    fun hasSevenPersonalitiesAndValidState() {
        val sim = CitySimulation(123L)
        assertEquals(7, PersonalityType.entries.size)
        val s = sim.currentState()
        assertEquals(CitySimulation.STATE_SIZE, s.size)
        assertTrue(s.all { it.isFinite() })
        assertTrue(sim.actionMask().any { it })
    }

    @Test
    fun runsFiveHundredStepsWithoutNaN() {
        val sim = CitySimulation(42L)
        repeat(500) {
            val mask = sim.actionMask()
            val action = mask.indexOfFirst { it }.coerceAtLeast(0)
            val res = sim.step(action)
            assertTrue(res.nextState.all { it.isFinite() })
            assertTrue(res.reward.isFinite())
        }
    }
}
