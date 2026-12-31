package com.cityai.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class CityAgentTest {
    @Test
    fun startsFromZeroDecisions() {
        val agent = CityAgent()
        assertEquals(0L, agent.decisionsMade)
    }
}
