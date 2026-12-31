package com.cityai.ai

class CityAgent {
    var decisionsMade: Long = 0
        private set

    fun status(): String = "IA Bebê (decisões: $decisionsMade) — pronta para aprender!"
}
