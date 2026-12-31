package com.cityai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.cityai.sim.CitySnapshot
import com.cityai.sim.DisasterType
import com.cityai.sim.PersonalityType
import com.cityai.sim.RevoltStage
import com.cityai.sim.TileType
import kotlin.math.min
import kotlin.math.sin

// 60 FPS sem recomposição: frameNanos é lido APENAS dentro da lambda do Canvas!
@Composable
fun CityMapCanvas(
    city: CitySnapshot,
    animate: Boolean,
    modifier: Modifier = Modifier
) {
    var frameNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        while (true) {
            withFrameNanos { frameNanos = it }
        }
    }

    val palette = remember { PersonalityType.entries.map { Color(it.colorHex) } }
    val citizenCount = remember(city.population) { min(35, (city.population / 12).coerceAtLeast(8)) }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .padding(8.dp)
            .clipToBounds()
    ) {
        val t = (frameNanos % 60_000_000_000L) * 1e-9f
        val shakeX = if (city.disasterType == DisasterType.QUAKE) sin(t * 48f) * 5f else 0f
        val shakeY = if (city.disasterType == DisasterType.QUAKE) sin(t * 37f) * 4f else 0f

        translate(left = shakeX, top = shakeY) {
            val n = city.mapSize
            val gap = 2.5.dp.toPx()
            val cellW = (size.width - gap * (n - 1)) / n
            val cellH = (size.height - gap * (n - 1)) / n

            for (r in 0 until n) {
                for (col in 0 until n) {
                    val tile = city.tiles[r * n + col]
                    val x = col * (cellW + gap)
                    val y = r * (cellH + gap)
                    drawTile(tile, x, y, cellW, cellH, t, r * 13 + col * 7)
                }
            }

            // Bonequinhos das 7 personalidades andando nas ruas principais (linha 4 e coluna 4)
            val roadCenterY = 4f * (cellH + gap) + cellH * 0.5f
            val roadCenterX = 4f * (cellW + gap) + cellW * 0.5f
            val protest = city.revoltStage.level >= 2

            for (i in 0 until citizenCount) {
                val pColor = if (protest && i % 2 == 0) Color(0xFFEF4444) else palette[i % 7]
                val speed = 0.08f + (i % 5) * 0.025f
                val progress = ((t * speed + i * 0.137f) % 1f)
                val dir = if (i % 2 == 0) progress else 1f - progress
                val lane = if (i % 4 < 2) -cellW * 0.18f else cellW * 0.18f
                val cx: Float
                val cy: Float
                if (protest && i < 14) {
                    // Manifestantes se reúnem pulsando no cruzamento central!
                    val ang = i * 0.45f + t * 2.5f
                    val rad = cellW * (0.45f + (i % 3) * 0.25f)
                    cx = roadCenterX + kotlin.math.cos(ang) * rad
                    cy = roadCenterY + sin(ang) * rad
                } else if (i % 2 == 0) {
                    cx = dir * size.width
                    cy = roadCenterY + lane
                } else {
                    cx = roadCenterX + lane
                    cy = dir * size.height
                }
                drawCircle(color = Color.Black.copy(alpha = 0.45f), radius = cellW * 0.11f, center = Offset(cx, cy + 1.5f))
                drawCircle(color = pColor, radius = cellW * 0.09f, center = Offset(cx, cy))
            }

            // Pulso vermelho no cruzamento em caso de greve/motim
            if (protest) {
                val pulse = 0.5f + 0.5f * sin(t * 7f)
                drawCircle(
                    color = Color(0xFFEF4444).copy(alpha = 0.25f + 0.25f * pulse),
                    radius = cellW * (0.9f + pulse * 0.5f),
                    center = Offset(roadCenterX, roadCenterY),
                    style = Stroke(width = 3f)
                )
            }

            // Névoa de poluição real
            if (city.pollution > 0.22f) {
                val alpha = ((city.pollution - 0.22f) * 0.42f).coerceIn(0f, 0.34f)
                drawRect(color = Color(0xFF78716C).copy(alpha = alpha))
            }

            // Efeitos climáticos / desastres
            when (city.disasterType) {
                DisasterType.FLOOD -> {
                    for (i in 0 until 28) {
                        val rx = ((i * 53f + t * 140f) % size.width)
                        val ry = ((i * 71f + t * 280f) % size.height)
                        drawLine(
                            color = Color(0xFF38BDF8).copy(alpha = 0.55f),
                            start = Offset(rx, ry),
                            end = Offset(rx - 8f, ry + 18f),
                            strokeWidth = 2f
                        )
                    }
                }
                DisasterType.DROUGHT -> {
                    drawRect(color = Color(0xFFF59E0B).copy(alpha = 0.16f + 0.06f * sin(t * 3f)))
                }
                DisasterType.BLACKOUT -> {
                    val blink = 0.45f + 0.18f * sin(t * 14f)
                    drawRect(color = Color.Black.copy(alpha = blink))
                }
                DisasterType.TOXIC_LEAK -> {
                    drawRect(color = Color(0xFF84CC16).copy(alpha = 0.22f + 0.08f * sin(t * 4f)))
                }
                else -> Unit
            }
        }
    }
}

private fun DrawScope.drawTile(
    tile: TileType,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    t: Float,
    seed: Int
) {
    // Base do lote
    drawRoundRect(
        color = if (tile == TileType.ROAD) Color(0xFF273449) else Color(0xFF162032),
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(5f, 5f)
    )

    when (tile) {
        TileType.EMPTY -> Unit
        TileType.ROAD -> {
            // Faixa central sutil
            drawLine(
                color = Color(0xFFFBBF24).copy(alpha = 0.35f),
                start = Offset(x + w * 0.25f, y + h * 0.5f),
                end = Offset(x + w * 0.75f, y + h * 0.5f),
                strokeWidth = 2f
            )
        }
        TileType.RESIDENTIAL -> {
            // Casinha com telhado
            drawRoundRect(
                color = Color(0xFF22C55E),
                topLeft = Offset(x + w * 0.18f, y + h * 0.44f),
                size = Size(w * 0.64f, h * 0.42f),
                cornerRadius = CornerRadius(2f, 2f)
            )
            val roof = Path().apply {
                moveTo(x + w * 0.10f, y + h * 0.46f)
                lineTo(x + w * 0.50f, y + h * 0.14f)
                lineTo(x + w * 0.90f, y + h * 0.46f)
                close()
            }
            drawPath(roof, color = Color(0xFF15803D))
            drawRect(color = Color(0xFFFEF08A), topLeft = Offset(x + w * 0.42f, y + h * 0.56f), size = Size(w * 0.16f, h * 0.16f))
        }
        TileType.COMMERCIAL -> {
            // Prédio comercial com janelas
            drawRoundRect(
                color = Color(0xFF0284C7),
                topLeft = Offset(x + w * 0.18f, y + h * 0.14f),
                size = Size(w * 0.64f, h * 0.74f),
                cornerRadius = CornerRadius(3f, 3f)
            )
            for (wr in 0..2) {
                for (wc in 0..1) {
                    drawRect(
                        color = Color(0xFFBAE6FD),
                        topLeft = Offset(x + w * (0.28f + wc * 0.28f), y + h * (0.24f + wr * 0.18f)),
                        size = Size(w * 0.14f, h * 0.10f)
                    )
                }
            }
        }
        TileType.INDUSTRIAL -> {
            // Fábrica + chaminé + fumaça subindo!
            drawRoundRect(
                color = Color(0xFFD97706),
                topLeft = Offset(x + w * 0.14f, y + h * 0.46f),
                size = Size(w * 0.72f, h * 0.40f),
                cornerRadius = CornerRadius(2f, 2f)
            )
            drawRect(color = Color(0xFF92400E), topLeft = Offset(x + w * 0.24f, y + h * 0.22f), size = Size(w * 0.14f, h * 0.26f))
            drawRect(color = Color(0xFF92400E), topLeft = Offset(x + w * 0.54f, y + h * 0.26f), size = Size(w * 0.14f, h * 0.22f))
            val puff = ((t * 0.9f + seed * 0.11f) % 1f)
            drawCircle(
                color = Color(0xFFD6D3D1).copy(alpha = (1f - puff) * 0.7f),
                radius = w * (0.09f + puff * 0.12f),
                center = Offset(x + w * 0.31f + puff * 5f, y + h * 0.20f - puff * h * 0.38f)
            )
        }
        TileType.CLEAN_POWER -> {
            // Painel solar brilhante
            drawRoundRect(
                color = Color(0xFF0D9488),
                topLeft = Offset(x + w * 0.16f, y + h * 0.22f),
                size = Size(w * 0.68f, h * 0.56f),
                cornerRadius = CornerRadius(3f, 3f)
            )
            drawLine(Color(0xFF99F6E4), Offset(x + w * 0.5f, y + h * 0.22f), Offset(x + w * 0.5f, y + h * 0.78f), 1.5f)
            drawLine(Color(0xFF99F6E4), Offset(x + w * 0.16f, y + h * 0.5f), Offset(x + w * 0.84f, y + h * 0.5f), 1.5f)
        }
        TileType.FOSSIL_POWER -> {
            // Usina térmica + fumaça cinza
            drawRoundRect(
                color = Color(0xFF475569),
                topLeft = Offset(x + w * 0.20f, y + h * 0.32f),
                size = Size(w * 0.60f, h * 0.54f),
                cornerRadius = CornerRadius(4f, 4f)
            )
            val puff = ((t * 0.7f + seed * 0.17f) % 1f)
            drawCircle(
                color = Color(0xFF94A3B8).copy(alpha = (1f - puff) * 0.75f),
                radius = w * (0.11f + puff * 0.14f),
                center = Offset(x + w * 0.50f, y + h * 0.26f - puff * h * 0.35f)
            )
        }
        TileType.HEALTH_EDU -> {
            // Hospital / Escola com cruz
            drawRoundRect(
                color = Color(0xFF7C3AED),
                topLeft = Offset(x + w * 0.16f, y + h * 0.18f),
                size = Size(w * 0.68f, h * 0.66f),
                cornerRadius = CornerRadius(4f, 4f)
            )
            drawRect(Color.White, Offset(x + w * 0.43f, y + h * 0.30f), Size(w * 0.14f, h * 0.42f))
            drawRect(Color.White, Offset(x + w * 0.29f, y + h * 0.44f), Size(w * 0.42f, h * 0.14f))
        }
        TileType.SECURITY -> {
            // Delegacia / Bombeiros (escudo)
            drawRoundRect(
                color = Color(0xFF2563EB),
                topLeft = Offset(x + w * 0.18f, y + h * 0.20f),
                size = Size(w * 0.64f, h * 0.62f),
                cornerRadius = CornerRadius(5f, 5f)
            )
            drawCircle(Color(0xFFDBEAFE), radius = w * 0.18f, center = Offset(x + w * 0.5f, y + h * 0.51f))
        }
        TileType.PARK -> {
            // Parque com árvores
            drawRoundRect(
                color = Color(0xFF14532D),
                topLeft = Offset(x + w * 0.10f, y + h * 0.10f),
                size = Size(w * 0.80f, h * 0.80f),
                cornerRadius = CornerRadius(6f, 6f)
            )
            drawCircle(Color(0xFF22C55E), radius = w * 0.21f, center = Offset(x + w * 0.36f, y + h * 0.40f))
            drawCircle(Color(0xFF4ADE80), radius = w * 0.17f, center = Offset(x + w * 0.66f, y + h * 0.58f))
        }
    }
}
