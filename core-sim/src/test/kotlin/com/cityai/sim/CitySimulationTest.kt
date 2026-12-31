package com.cityai.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CitySimulationTest {
    @Test
    fun contractMatchesNamesAndSizes() {
        assertEquals(7, PersonalityType.entries.size)
        assertEquals(CitySimulation.STATE_SIZE, CitySimulation.FEATURE_NAMES.size)
        assertEquals(CitySimulation.STATE_SIZE, CitySimulation.FEATURE_NAMES.toSet().size)
        assertEquals(CitySimulation.ACTION_COUNT, CitySimulation.ACTION_NAMES.size)
        assertEquals(CitySimulation.ACTION_COUNT, CitySimulation.ACTION_NAMES.toSet().size)
    }

    @Test
    fun antiExploitParksDoNotEraseIndustrialPollution() {
        val sim = CitySimulation(1L)
        sim.configureForTest(ind = 3, fossilPwr = 3, park = 7)
        var maxPollution = 0f
        repeat(30) {
            val res = sim.step(CityAction.HOLD.ordinal)
            maxPollution = maxOf(maxPollution, res.snapshot.pollution)
        }
        assertTrue("Poluição deveria ficar alta: $maxPollution", maxPollution > 0.40f)
    }

    @Test
    fun antiExploitSecurityCannotSilenceHighTaxRebels() {
        val sim = CitySimulation(2L)
        sim.configureForTest(security = 5, tax = 0.32f, subsidy = 0.05f)
        var maxRevolt = 0
        var maxRebelTension = 0f
        var endedByRevolution = false
        repeat(30) {
            val res = sim.step(CityAction.HOLD.ordinal)
            if (res.endReason == "Revolução") endedByRevolution = true
            maxRevolt = maxOf(maxRevolt, res.snapshot.revoltStage.level)
            val rebel = res.snapshot.personalities.first { it.type == PersonalityType.REBEL }
            maxRebelTension = maxOf(maxRebelTension, rebel.tension)
        }
        assertTrue("Rebeldes deveriam ficar furiosos: $maxRebelTension", maxRebelTension > 0.70f)
        assertTrue("Deveria haver revolta ou revolução: $maxRevolt / $endedByRevolution", maxRevolt >= 2 || endedByRevolution)
    }

    @Test
    fun antiExploitCommerceSaturatesAndCivilDefenseScales() {
        val sim = CitySimulation(3L)
        val smallCost = sim.actionCost(CityAction.CIVIL_DEFENSE)
        // Saturação de comércio em cidade pequena
        sim.configureForTest(com = 14, ind = 2, res = 3, pop = 160.0)
        sim.step(CityAction.HOLD.ordinal)
        assertTrue("Saturação deveria ser > 45%: ${sim.snapshot().commerceSaturation}", sim.snapshot().commerceSaturation > 0.45f)
        // Custo proporcional de Defesa Civil em cidade grande com moradia suficiente
        sim.configureForTest(res = 12, pop = 800.0)
        assertTrue(sim.actionCost(CityAction.CIVIL_DEFENSE) > smallCost * 1.8)
    }

    @Test
    fun simulationIsDeterministicWithSameSeed() {
        val a = CitySimulation(777L)
        val b = CitySimulation(777L)
        repeat(60) { i ->
            val act = if (i % 5 == 0) CityAction.TAX_UP.ordinal else CityAction.HOLD.ordinal
            val ra = a.step(act)
            val rb = b.step(act)
            assertEquals(ra.reward, rb.reward, 1e-6f)
            assertEquals(ra.snapshot.cash, rb.snapshot.cash, 1e-6)
        }
    }
}
