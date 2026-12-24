package com.angelfirela.brawlermaker.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Everything a brawler's model has to be able to do. [columns] are the skin's animations each one stands in
 * for. Higher [priority] wins, and [fadeMs] lets the ones below take over again at the end.
 */
enum class Move(
    val label: String, internal val columns: List<String>, internal val frames: Int, internal val loops: Boolean,
    internal val priority: String, internal val fadeMs: Int = 0, private val words: String,
) {
    IDLE("Idle", listOf(
        "IdleAnim", "PrimarySkillAnim", "SecondarySkillAnim", "ReloadingAnim", "HeroScreenIdleAnim",
        "HappyEnterAnim", "SadEnterAnim", "EnterAnim", "ProfileAnim",
    ), 40, true, "", words = "idle|stand|breath"),
    WALK("Walk", listOf("WalkAnim"), 24, true, "1", words = "walk|run|jog|move"),
    ATTACK("Attack", listOf("PrimarySkillRecoilAnim"), 10, false, "4", 100, "attack|shoot|fire|punch|primary|slash|swing|hit"),
    SUPER("Super", listOf("SecondarySkillRecoilAnim"), 14, false, "4", 100, "super|ulti|secondary|special|cast"),
    PUSHED("Pushed", listOf("PushbackAnim"), 10, false, "5", 100, "push|knock|hurt|damage"),
    WIN("Win", listOf("HappyAnim", "HeroScreenAnim", "SignatureAnim", "IntroAnim"), 32, false, "5", words = "win|happy|victory|dance|cheer|celebrat"),
    WIN_LOOP("Win loop", listOf("HappyLoopAnim", "HeroScreenLoopAnim"), 20, true, "1", words = "(win|happy|victory|dance|cheer).*loop"),
    LOSE("Lose", listOf("SadAnim"), 20, false, "5", words = "lose|sad|defeat|death|die|dead"),
    LOSE_LOOP("Lose loop", listOf("SadLoopAnim"), 40, true, "1", words = "(lose|sad|defeat).*loop");

    internal val id = name.split('_').joinToString("") { it.lowercase().replaceFirstChar(Char::uppercaseChar) }

    /** Whether an animation called [animation] looks like it was made for this. */
    internal fun matches(animation: String): Boolean {
        val spaced = animation.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").lowercase()
        return Regex("(^|[^a-z])($words)").containsMatchIn(spaced)
    }

    /** How a model without an animation of its own moves, with [t] going from 0 to 1. */
    internal fun motion(t: Double, height: Double, rolls: Boolean = false): Matrix {
        val wave = sin(t * 2 * PI)
        val arc = sin(t * PI)
        fun at(y: Double = 0.0, z: Double = 0.0) = Matrix.translation(Vector(0.0, y, z))
        fun squash(amount: Double) = Matrix.of(Quaternion.NONE, Vector.ZERO, Vector(1 + amount / 2, 1 - amount, 1 + amount / 2))
        return when (this) {
            IDLE -> squash(0.025 * wave)
            WALK -> if (rolls) at(height / 2) * Matrix.pitch(360 * t) * at(-height / 2)
            else at(0.12 * height * abs(wave)) * Matrix.roll(9 * wave)
            ATTACK -> at(z = -0.18 * height * arc) * Matrix.pitch(-14 * arc)
            SUPER -> at(0.25 * height * arc) * Matrix.spin(360 * t)
            PUSHED -> Matrix.pitch(-22 * arc)
            WIN -> at(0.45 * height * abs(wave)) * Matrix.spin(360 * t)
            WIN_LOOP -> at(0.2 * height * arc) * squash(-0.12 * arc)
            LOSE -> squash(SAD_SQUASH * t)
            LOSE_LOOP -> squash(SAD_SQUASH + 0.02 * wave)
        }
    }

    companion object {
        private const val SAD_SQUASH = 0.35

        /** What the user can turn off. Winning and losing go on in a loop, which belongs with how they start. */
        val switches: List<Set<Move>> = listOf(
            setOf(IDLE), setOf(WALK), setOf(ATTACK), setOf(SUPER), setOf(PUSHED), setOf(WIN, WIN_LOOP), setOf(LOSE, LOSE_LOOP),
        )
    }
}

/** An animation file for [move]. [last] is where it stops; looping ones hold a copy of their first frame after it. */
internal class MoveClip(val move: Move, val bytes: ByteArray, val last: Int) {
    companion object {
        /** [bones] says where each bone is at every step from 0 to [length]. */
        fun of(move: Move, length: Int, bones: List<Pair<String, (Int) -> Matrix>>): MoveClip {
            val nodes = bones.map { (name, at) ->
                var previous: Quaternion? = null
                val frames = (0..length).map { step -> at(step).toFrame(step + 1, previous).also { previous = it.rotation } }
                val still = frames.all { it.rotation == frames[0].rotation && it.position == frames[0].position && it.scale == frames[0].scale }
                // The file's length comes from its longest bone, so only the others can be shortened.
                Scw.Node(name, "", emptyList(), if (still && name != bones[0].first) frames.take(1) else frames)
            }
            return MoveClip(move, Scw.animation(nodes).toBytes(), if (move.loops) length else length + 1)
        }
    }
}

/** Bones that Tick's head has, which is known to work as a brawler. Nothing is attached to them. */
internal val EXTRA_BONES = listOf("head_s", "hat_01_s")
