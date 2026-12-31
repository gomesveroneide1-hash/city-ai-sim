package com.cityai.sim

import org.junit.Assert.assertEquals
import org.junit.Test

class PersonalityTypeTest {
    @Test
    fun hasSevenDistinctPersonalities() {
        assertEquals(7, PersonalityType.entries.size)
    }
}
