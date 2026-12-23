package com.angelfirela.brawlermaker.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sin

/** How a projectile flies. Distances are in the game's units, 300 to a tile. */
class Flight(
    val speed: Int,
    val radius: Int,
    /** Lobbed over walls, and lands at the aimed spot. */
    val thrown: Boolean,
    val constantFlyTime: Boolean,
    val minSpreadDistance: Int,
    /** Radius of what it leaves where it lands, or 0. */
    val areaRadius: Int,
) {
    companion object {
        val DEFAULT = Flight(3000, 100, thrown = false, constantFlyTime = false, minSpreadDistance = 0, areaRadius = 0)
    }
}

/** One bullet of an attack aimed to the right. Distances are in tiles, times in milliseconds. */
class Shot(
    val delayMs: Int, val flightMs: Float,
    val startX: Float, val startY: Float,
    val endX: Float, val endY: Float,
    val radius: Float, val areaRadius: Float, val thrown: Boolean,
)

/**
 * Where every bullet of [skill] goes, following the game's own rules for each `AttackPattern`:
 * a fan by default, a sweep for Leon and Bo, a wave for Pam and 8-Bit, scattered bombs for Barley's super...
 */
fun shotsOf(skill: Skill, style: SkillStyle, flight: Flight): List<Shot> {
    val range = skill.range * 100.0
    val volleys = style.volleys.coerceAtMost(40)
    return (0 until volleys).flatMap { volley ->
        val delay = volley * style.volleyDelayMs
        val gun = if (style.twoGunsOffset == 0) 0.0 else if (volley % 2 == 0) -style.twoGunsOffset.toDouble() else style.twoGunsOffset.toDouble()
        fun shot(x: Double, y: Double, slower: Double = 0.0, shift: Double = gun): Shot {
            val speed = (flight.speed - slower).coerceAtLeast(100.0)
            val time = if (flight.constantFlyTime) CONSTANT_FLIGHT_MS else hypot(x, y) / speed * 1000
            fun tiles(units: Double) = (units / TILE).toFloat()
            return Shot(
                delay, time.toFloat().coerceAtLeast(60f), 0f, tiles(shift), tiles(x), tiles(y + shift),
                tiles(flight.radius.toDouble()), if (flight.thrown) tiles(flight.areaRadius.toDouble()) else 0f, flight.thrown,
            )
        }
        when (style.pattern) {
            SCATTER if skill.projectiles < 2 -> listOf(scatter(volley, skill.spread, range, flight).let { (dx, dy) -> shot(range + dx, dy) })
            RICO, SWEEP, WAVE, ALTERNATING -> {
                val offset = sweep(style.pattern, volley, volleys, skill.spread)
                val (x, y) = aim(offset, range, flight)
                listOf(shot(x, y))
            }
            PARALLEL -> List(skill.projectiles) { i ->
                shot(range, 0.0, shift = (i - (skill.projectiles - 1) / 2.0) * 2 * flight.radius)
            }
            else -> List(skill.projectiles) { i ->
                val offset = if (skill.projectiles < 2) 0 else -skill.spread + i * (2 * skill.spread / (skill.projectiles - 1))
                val late = style.pattern == EMZ && i % 2 == 1
                val slower = when {
                    late -> flight.speed / 4.0
                    style.pattern == SANDY -> flight.speed / 7.0 * i
                    else -> stagger(flight.speed, skill.projectiles, volley, i)
                }
                val (x, y) = aim(offset, if (late) range * 0.75 else range, flight)
                shot(x, y, slower)
            }
        }
    }
}

/** False where the game fires bullets one by one and ignores [Skill.projectiles]. */
val SkillStyle.usesProjectileCount: Boolean get() = firesProjectiles && pattern !in setOf(RICO, SWEEP, WAVE, ALTERNATING)

/** Half the width of the aiming cone in degrees. `Spread` is how far to the side a bullet goes for every 300 units forward. */
fun spreadDegrees(spread: Int) = Math.toDegrees(atan2(spread.toDouble(), TILE)).toFloat()

private fun sweep(pattern: Int, volley: Int, volleys: Int, spread: Int): Int {
    val last = volleys - 1
    fun wave(degrees: Int) = if (last == 0) 0 else (sin(volley * degrees / last * PI / 180) * spread).toInt()
    return when (pattern) {
        SWEEP -> if (last == 0) 0 else volley * (2 * spread / last) - spread
        WAVE -> wave(720)
        ALTERNATING -> if (volley == 0) 0 else {
            val step = if (volleys / 2 == 0) 0 else spread / (volleys / 2)
            val side = step * ((volley + 1) / 2)
            if (volley % 2 == 1) -side else side
        }
        else -> if (volleys >= 5) wave(1080) else listOf(0, spread, -spread)[volley % 3]
    }
}

private fun aim(offset: Int, range: Double, flight: Flight): Pair<Double, Double> {
    val side = when {
        flight.constantFlyTime -> 3.0 * offset
        flight.thrown -> maxOf(range, flight.minSpreadDistance.toDouble()) * offset / TILE
        else -> range * offset / TILE
    }
    // Bombs land beside the aimed spot; bullets turn towards it but fly no further.
    val shorten = if (flight.thrown || abs(side) < 1) 1.0 else range / hypot(range, side)
    return range * shorten to side * shorten
}

private fun scatter(volley: Int, spread: Int, range: Double, flight: Flight): Pair<Double, Double> {
    val side = if (flight.constantFlyTime) spread * 3.0 else maxOf(range, flight.minSpreadDistance.toDouble()) * spread / TILE
    return when (volley % 5) {
        1 -> -side to -side
        2 -> side to -side
        3 -> -side to side
        4 -> side to side
        else -> 0.0 to 0.0
    }
}

/** Fans of four bullets and more aren't a clean line: some fly a bit slower. */
private fun stagger(speed: Int, count: Int, volley: Int, bullet: Int): Double {
    if (count < 4) return 0.0
    return when ((volley + bullet) % (if (count == 5) 2 else 3)) {
        2 -> speed / 7.0
        1 -> speed / 14.0
        else -> 0.0
    }
}

private const val TILE = 300.0
private const val CONSTANT_FLIGHT_MS = 900.0
private const val RICO = 1
private const val SWEEP = 2
private const val WAVE = 3
private const val SANDY = 4
private const val EMZ = 5
private const val ALTERNATING = 6
private const val PARALLEL = 7
private const val SCATTER = 9
