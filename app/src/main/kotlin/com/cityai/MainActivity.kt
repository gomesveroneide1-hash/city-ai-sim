package com.cityai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cityai.sim.CityAction
import com.cityai.sim.DisasterType
import com.cityai.sim.EventTone
import com.cityai.sim.GenerationRecord
import com.cityai.sim.HistoryPoint
import com.cityai.sim.RevoltStage
import com.cityai.sim.TileType
import kotlin.math.abs
import kotlin.math.max

private val BgDark = Color(0xFF0B1120)
private val CardDark = Color(0xFF111827)
private val SurfaceAlt = Color(0xFF1E293B)
private val AccentBlue = Color(0xFF38BDF8)
private val AccentGreen = Color(0xFF10B981)
private val AccentAmber = Color(0xFFF59E0B)
private val AccentRed = Color(0xFFEF4444)
private val TextMuted = Color(0xFF94A3B8)

private val AppColors = darkColorScheme(
    primary = AccentBlue,
    secondary = AccentGreen,
    error = AccentRed,
    background = BgDark,
    surface = CardDark,
    surfaceVariant = SurfaceAlt,
    onBackground = Color(0xFFF8FAFC),
    onSurface = Color(0xFFF8FAFC),
    onSurfaceVariant = TextMuted
)

class MainActivity : ComponentActivity() {
    private lateinit var controller: CityController

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null && ::controller.isInitialized) {
            try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(controller.exportBrainText().toByteArray(Charsets.UTF_8))
                }
            } catch (_: Exception) {
            }
        }
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && ::controller.isInitialized) {
            try {
                val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!text.isNullOrBlank()) controller.importBrainText(text)
            } catch (_: Exception) {
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = CityController(this)
        setContent {
            MaterialTheme(colorScheme = AppColors) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDark) {
                    val ui by controller.state.collectAsStateWithLifecycle()
                    CityAiRoot(
                        ui = ui,
                        controller = controller,
                        onExport = { exportLauncher.launch("cityai_brain_backup.json") },
                        onImport = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                    )
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (::controller.isInitialized) controller.saveBrain(silent = true)
    }

    override fun onDestroy() {
        if (::controller.isInitialized) controller.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun CityAiRoot(
    ui: AppUiState,
    controller: CityController,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("🗺️" to "Mapa", "📊" to "Stats", "🧠" to "IA", "📰" to "Jornal")

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        containerColor = BgDark,
        bottomBar = {
            NavigationBar(containerColor = CardDark) {
                tabs.forEachIndexed { idx, (icon, label) ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Text(icon, fontSize = 18.sp) },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> MapScreen(ui, controller)
                1 -> StatsScreen(ui)
                2 -> BrainScreen(ui, controller, onExport, onImport)
                else -> JournalScreen(ui)
            }
        }
    }
}

@Composable
private fun MapScreen(ui: AppUiState, controller: CityController) {
    val c = ui.city
    val b = ui.brain
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("CityAI • Cidade #${c.generation}", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    "Dia ${c.day} • ${c.economicCycle.icon} ${c.economicCycle.label} • Tech ${fmt1(c.techLevel)}x",
                    fontSize = 12.sp,
                    color = TextMuted
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(SurfaceAlt)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text("🧠 ${b.stageLabel}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KpiCard(
                "Caixa", fmtMoney(c.cash),
                "${if (c.lastIncome >= c.lastExpense) "+" else ""}${fmtMoney(c.lastIncome - c.lastExpense)}/d",
                if (c.cash >= 0) AccentGreen else AccentRed,
                Modifier.weight(1f)
            )
            KpiCard("Riqueza", fmtMoney(c.netWealth), "PIB ${fmtMoney(c.lastGdp)}", AccentBlue, Modifier.weight(1f))
            KpiCard("População", "${c.population}", "Conf ${(c.trustInAi * 100).toInt()}%", Color.White, Modifier.weight(1f))
        }

        if (c.disasterType != DisasterType.NONE) {
            AlertBanner("${c.disasterType.icon} ${c.disasterType.label} ativo (${c.disasterDays}d)!", AccentRed)
        } else if (c.alertType != DisasterType.NONE) {
            AlertBanner("${c.alertType.icon} Alerta: ${c.alertType.label} em ${c.alertDays}d (Escudo: ${c.emergencyShield})", AccentAmber)
        }
        if (c.revoltStage != RevoltStage.CALM) {
            val col = if (c.revoltStage.level >= 2) AccentRed else AccentAmber
            AlertBanner("🔥 ${c.revoltStage.label} • Confiança ${(c.trustInAi * 100).toInt()}%", col)
        }

        val borderColor = when {
            c.disasterType != DisasterType.NONE || c.revoltStage.level >= 2 -> AccentRed
            c.alertType != DisasterType.NONE -> AccentAmber
            else -> SurfaceAlt
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(2.dp, borderColor, RoundedCornerShape(14.dp))
        ) {
            CityMapCanvas(
                city = c,
                animate = ui.speed != SimSpeed.PAUSE
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            LegendDot(TileType.RESIDENTIAL.colorHex, "Casa")
            LegendDot(TileType.COMMERCIAL.colorHex, "Com.")
            LegendDot(TileType.INDUSTRIAL.colorHex, "Ind.")
            LegendDot(TileType.CLEAN_POWER.colorHex, "Solar")
            LegendDot(TileType.HEALTH_EDU.colorHex, "Saúde")
            LegendDot(TileType.PARK.colorHex, "Parque")
        }

        Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(12.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        if (ui.lastActionWasExplore) "🎲 Experimento" else "🧠 Estratégia",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (ui.lastActionWasExplore) AccentAmber else AccentBlue
                    )
                    Text(
                        "Recompensa ${if (ui.lastReward >= 0) "+" else ""}${fmt2(ui.lastReward)}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (ui.lastReward >= 0) AccentGreen else AccentRed
                    )
                }
                Text(
                    "${ui.lastActionIcon} ${ui.lastActionLabel}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (b.isSurprised) "⚡ Susto! Ajustando os pesos..."
                    else "Decisões: ${b.totalDecisions} • ε ${(b.epsilon * 100).toInt()}% • Energia ${c.powerSupply}/${c.powerDemand} • Pol ${(c.pollution * 100).toInt()}%",
                    fontSize = 11.sp,
                    color = if (b.isSurprised) AccentAmber else TextMuted
                )
            }
        }

        // Botões de velocidade perfeitamente centralizados!
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SimSpeed.entries.forEach { spd ->
                val selected = ui.speed == spd
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) AccentBlue.copy(alpha = 0.25f) else CardDark)
                        .border(1.dp, if (selected) AccentBlue else SurfaceAlt, RoundedCornerShape(10.dp))
                        .clickable { controller.setSpeed(spd) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        spd.label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) AccentBlue else Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun StatsScreen(ui: AppUiState) {
    val c = ui.city
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Estatísticas • Cidade #${c.generation}", fontWeight = FontWeight.Bold, fontSize = 18.sp)

        ChartCard(
            title = "Riqueza & Caixa",
            points = c.history,
            primaryColor = AccentBlue,
            secondaryColor = AccentGreen,
            primarySelector = { it.wealth },
            secondarySelector = { it.cash },
            legend = "Azul: Riqueza • Verde: Caixa"
        )

        ChartCard(
            title = "PIB por Dia",
            points = c.history,
            primaryColor = AccentAmber,
            secondaryColor = null,
            primarySelector = { it.gdp },
            secondarySelector = null,
            legend = "${c.economicCycle.icon} ${c.economicCycle.label}"
        )

        Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(12.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("Infraestrutura & Economia", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                CleanMetricBar("Energia (${c.powerSupply}/${c.powerDemand})", (c.powerSupply.toFloat() / max(1, c.powerDemand)).coerceIn(0f, 1f), AccentBlue)
                CleanMetricBar("Confiança na IA (${(c.trustInAi * 100).toInt()}%)", c.trustInAi, if (c.trustInAi > 0.45f) AccentGreen else AccentRed)
                CleanMetricBar("Emprego (${((1f - c.unemployment) * 100).toInt()}%)", 1f - c.unemployment, AccentGreen)
                CleanMetricBar("Poluição (${(c.pollution * 100).toInt()}%)", c.pollution, if (c.pollution > 0.55f) AccentRed else AccentAmber)
                CleanMetricBar("Saturação Comércio (${(c.commerceSaturation * 100).toInt()}%)", c.commerceSaturation, if (c.commerceSaturation > 0.4f) AccentAmber else AccentBlue)
                CleanMetricBar("Imposto (${(c.taxRate * 100).toInt()}%) • Subsídio (${(c.subsidyRate * 100).toInt()}%)", c.taxRate / 0.45f, AccentBlue)
                Text(
                    "Def.Civil ${c.emergencyShield}/6 (${fmtMoney(c.civilDefenseCost)}) • Mor:${c.residential} Com:${c.commercial} Ind:${c.industrial} Sol:${c.cleanPower} Fós:${c.fossilPower} Saú:${c.healthEdu} Seg:${c.security} Pq:${c.parks}",
                    fontSize = 10.sp,
                    color = TextMuted
                )
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(12.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("As 7 Personalidades", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Humor (esq) | Tensão (dir)", fontSize = 10.sp, color = TextMuted)
                }
                c.personalities.forEach { p ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(Color(p.type.colorHex)))
                                Spacer(Modifier.width(6.dp))
                                Text("${p.type.label} (${(p.share * 100).toInt()}%)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                "${(p.happiness * 100).toInt()}%  |  ${(p.tension * 100).toInt()}%",
                                fontSize = 11.sp,
                                color = if (p.tension > 0.55f) AccentRed else TextMuted
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CleanBar(p.happiness, if (p.happiness >= 0.5f) AccentGreen else AccentAmber, Modifier.weight(1f))
                            CleanBar(p.tension, if (p.tension >= 0.55f) AccentRed else Color(0xFF64748B), Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        GenerationChartCard(c.generations)
    }
}

@Composable
private fun BrainScreen(
    ui: AppUiState,
    controller: CityController,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    val b = ui.brain
    var confirmReset by remember { mutableStateOf(false) }
    val actions = CityAction.entries

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Raio-X: Mente da IA", fontWeight = FontWeight.Bold, fontSize = 18.sp)

        Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(12.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Estágio emergente", color = TextMuted, fontSize = 12.sp)
                    Text(b.stageLabel, color = AccentBlue, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Decisões: ${b.totalDecisions}", fontSize = 12.sp)
                    Text("Treinos: ${b.totalTrainUpdates} • Plasticidade: ${b.plasticityResets}", fontSize = 11.sp, color = TextMuted)
                }
                CleanMetricBar("Exploração / Curiosidade (${(b.epsilon * 100).toInt()}%)", b.epsilon, AccentAmber)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Recompensa média: ${fmt2(b.avgReward)}", fontSize = 12.sp, color = if (b.avgReward >= 0) AccentGreen else AccentRed)
                    Text("TD-Error: ${fmt2(b.avgTdError)}", fontSize = 12.sp, color = if (b.isSurprised) AccentAmber else TextMuted)
                }
                Text("Memória: ${b.normalMemory}/4000 normais • ${b.rareMemory}/1500 crises raras", fontSize = 11.sp, color = TextMuted)
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(12.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Top 3 Ações Avaliadas (Q-Value)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                val top = b.lastDecision?.topActions.orEmpty()
                if (top.isEmpty()) {
                    Text("Aguardando a primeira decisão...", fontSize = 12.sp, color = TextMuted)
                } else {
                    top.forEachIndexed { idx, ev ->
                        val act = actions[ev.actionIndex]
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${idx + 1}. ${act.icon} ${act.label}", fontSize = 13.sp, fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Normal)
                            Text("Q = ${fmt2(ev.qValue)}", fontSize = 12.sp, color = if (idx == 0) AccentBlue else TextMuted, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(12.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Aprendizado contínuo", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Se desligar, congela os pesos atuais", fontSize = 11.sp, color = TextMuted)
                    }
                    Switch(checked = ui.learningEnabled, onCheckedChange = { controller.setLearningEnabled(it) })
                }
                if (ui.saveMessage.isNotBlank()) {
                    Text(ui.saveMessage, fontSize = 11.sp, color = AccentGreen)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { controller.saveBrain(silent = false) }, modifier = Modifier.weight(1f)) {
                        Text("Salvar Agora", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { controller.newCityKeepBrain() }, modifier = Modifier.weight(1f)) {
                        Text("Nova Cidade", fontSize = 12.sp)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f)) {
                        Text("📤 Exportar JSON", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f)) {
                        Text("📥 Importar JSON", fontSize = 11.sp)
                    }
                }
                Button(
                    onClick = {
                        if (confirmReset) {
                            controller.resetBrainFromZero()
                            confirmReset = false
                        } else {
                            confirmReset = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (confirmReset) "Toque de novo para confirmar: ZERAR IA" else "Zerar Cérebro (nova IA bebê)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(12.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sandbox: Testar a IA com Desastres", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DisasterBtn(DisasterType.FLOOD, controller, Modifier.weight(1f))
                    DisasterBtn(DisasterType.QUAKE, controller, Modifier.weight(1f))
                    DisasterBtn(DisasterType.DROUGHT, controller, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DisasterBtn(DisasterType.BLACKOUT, controller, Modifier.weight(1f))
                    DisasterBtn(DisasterType.TOXIC_LEAK, controller, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun JournalScreen(ui: AppUiState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Jornal da Cidade", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ui.city.events) { ev ->
                val accent = when (ev.tone) {
                    EventTone.GOOD -> AccentGreen
                    EventTone.WARN -> AccentAmber
                    EventTone.CRIT -> AccentRed
                    EventTone.INFO -> AccentBlue
                }
                Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.width(4.dp).height(28.dp).clip(RoundedCornerShape(2.dp)).background(accent))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Cidade #${ev.generation} • Dia ${ev.day}", fontSize = 10.sp, color = TextMuted)
                            Text(ev.message, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiCard(title: String, value: String, sub: String, valueColor: Color, modifier: Modifier = Modifier) {
    Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(10.dp), modifier = modifier) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(title, fontSize = 11.sp, color = TextMuted)
            Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = valueColor, maxLines = 1)
            Text(sub, fontSize = 10.sp, color = TextMuted, maxLines = 1)
        }
    }
}

@Composable
private fun AlertBanner(text: String, color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.2f))
            .border(1.dp, color, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun LegendDot(colorHex: Long, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(Color(colorHex)))
        Spacer(Modifier.width(3.dp))
        Text(label, fontSize = 10.sp, color = TextMuted)
    }
}

@Composable
private fun CleanBar(progress: Float, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(7.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(SurfaceAlt)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .clip(RoundedCornerShape(4.dp))
                .background(color)
        )
    }
}

@Composable
private fun CleanMetricBar(label: String, value: Float, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, fontSize = 11.sp, color = Color(0xFFE2E8F0))
        CleanBar(value, color, Modifier.fillMaxWidth())
    }
}

@Composable
private fun DisasterBtn(type: DisasterType, controller: CityController, modifier: Modifier = Modifier) {
    OutlinedButton(onClick = { controller.triggerDisaster(type) }, modifier = modifier) {
        Text("${type.icon} ${type.label.split(" ").first()}", fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun GenerationChartCard(generations: List<GenerationRecord>) {
    Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(12.dp)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Histórico de Cidades (Gerações)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            if (generations.isEmpty()) {
                Text("Quando a primeira cidade cair ou vencer, a comparação aparecerá aqui!", fontSize = 12.sp, color = TextMuted)
            } else {
                val recent = generations.take(10).reversed()
                val maxDays = max(1, recent.maxOf { it.daysSurvived })
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    recent.forEach { g ->
                        val frac = (g.daysSurvived.toFloat() / maxDays).coerceIn(0.08f, 1f)
                        val barColor = if (g.endReason == "Era Próspera") AccentGreen else AccentRed
                        Column(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = Arrangement.Bottom,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.75f)
                                    .fillMaxHeight(frac * 0.78f)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(barColor)
                            )
                            Text("#${g.generation}", fontSize = 9.sp, color = TextMuted)
                        }
                    }
                }
                generations.take(8).forEach { g ->
                    val col = if (g.endReason == "Era Próspera") AccentGreen else AccentRed
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("#${g.generation} • ${g.daysSurvived}d • Pico ${fmtMoney(g.peakWealth)}", fontSize = 12.sp)
                        Text(g.endReason, fontSize = 12.sp, color = col, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartCard(
    title: String,
    points: List<HistoryPoint>,
    primaryColor: Color,
    secondaryColor: Color?,
    primarySelector: (HistoryPoint) -> Double,
    secondarySelector: ((HistoryPoint) -> Double)?,
    legend: String
) {
    val vals1 = points.map(primarySelector)
    val vals2 = secondarySelector?.let { sel -> points.map(sel) }
    var minV = vals1.minOrNull() ?: 0.0
    var maxV = vals1.maxOrNull() ?: 1.0
    if (vals2 != null) {
        minV = minOf(minV, vals2.minOrNull() ?: 0.0)
        maxV = maxOf(maxV, vals2.maxOrNull() ?: 1.0)
    }

    Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(12.dp)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(legend, fontSize = 10.sp, color = TextMuted)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Max: ${fmtMoney(maxV)}", fontSize = 10.sp, color = TextMuted)
                Text("Min: ${fmtMoney(minV)}", fontSize = 10.sp, color = TextMuted)
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(108.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF0F172A))
                    .clipToBounds()
            ) {
                // Linhas de grade sutis
                for (i in 1..3) {
                    val gy = size.height * i / 4f
                    drawLine(
                        color = Color.White.copy(alpha = 0.06f),
                        start = androidx.compose.ui.geometry.Offset(0f, gy),
                        end = androidx.compose.ui.geometry.Offset(size.width, gy),
                        strokeWidth = 1f
                    )
                }
                if (points.size < 2) return@Canvas
                val span = max(1.0, maxV - minV)

                fun buildLinePath(vals: List<Double>): Path {
                    val path = Path()
                    vals.forEachIndexed { idx, v ->
                        val x = idx.toFloat() / (vals.size - 1) * size.width
                        val y = size.height - ((v - minV) / span).toFloat() * (size.height - 16f) - 8f
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    return path
                }

                val pPath = buildLinePath(vals1)
                val fillPath = Path().apply {
                    addPath(pPath)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(fillPath, color = primaryColor.copy(alpha = 0.14f))
                drawPath(pPath, color = primaryColor, style = Stroke(width = 4f))
                if (vals2 != null && secondaryColor != null) {
                    drawPath(buildLinePath(vals2), color = secondaryColor, style = Stroke(width = 3f))
                }
            }
        }
    }
}

private fun fmtMoney(v: Double): String {
    val sign = if (v < 0) "-" else ""
    val a = abs(v)
    return when {
        a >= 1_000_000 -> "${sign}$${fmt1((a / 1_000_000).toFloat())}M"
        a >= 10_000 -> "${sign}$${fmt1((a / 1_000).toFloat())}k"
        else -> "${sign}$${a.toInt()}"
    }
}

private fun fmt1(v: Float): String {
    val t = (v * 10f).toInt()
    return "${t / 10}.${abs(t % 10)}"
}

private fun fmt2(v: Float): String {
    val t = (v * 100f).toInt()
    val frac = abs(t % 100).toString().padStart(2, '0')
    val sign = if (v < 0f && t / 100 == 0) "-" else ""
    return "$sign${t / 100}.$frac"
}
