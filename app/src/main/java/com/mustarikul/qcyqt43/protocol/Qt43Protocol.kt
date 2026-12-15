package com.mustarikul.qcyqt43.protocol

import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger

enum class EqPreset(val id: Int, val label: String) {
    DEFAULT(1, "Default"),
    POP(2, "Pop"),
    HEAVY_BASS(3, "Heavy Bass"),
    ROCK(4, "Rock"),
    SOFT(5, "Soft"),
    CLASSIC(6, "Classic");

    companion object {
        fun fromId(id: Int): EqPreset? = entries.firstOrNull { it.id == id }
    }
}

enum class GestureAction(val id: Int, val label: String) {
    NOTHING(0, "Nothing"),
    PLAY_PAUSE(1, "Play or pause"),
    PREVIOUS(2, "Previous track"),
    NEXT(3, "Next track"),
    VOICE_ASSISTANT(4, "Voice assistant"),
    VOLUME_UP(5, "Volume up"),
    VOLUME_DOWN(6, "Volume down"),
    GAME_MODE(7, "Game mode");

    companion object {
        fun fromId(id: Int): GestureAction = entries.firstOrNull { it.id == id } ?: NOTHING
    }
}

enum class GestureType(val id: Int, val label: String) {
    SINGLE(1, "Single tap"),
    DOUBLE(2, "Double tap"),
    TRIPLE(3, "Triple tap"),
    HOLD(4, "Touch and hold")
}

data class Qt43State(
    val connected: Boolean = false,
    val statusText: String = "Disconnected",
    val deviceName: String = "QCY QT43",
    val firmware: String = "0.2.0.5",
    val batteryLeft: Int? = null,
    val batteryRight: Int? = null,
    val batteryCase: Int? = null,
    val eqPresetId: Int = EqPreset.DEFAULT.id,
    val eqGains: List<Int> = List(10) { 0 },
    val balance: Int = 50,
    val gameMode: Boolean = false,
    val sleepMode: Boolean = false,
    val promptVolume: Int = 5,
    val autoPowerOffMinutes: Int = 0,
    val gestures: Map<Pair<Int, Int>, Int> = emptyMap()
)

object Qt43Protocol {
    val EQ_FREQS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    private val seq = AtomicInteger(1)
    private fun nextSeq(): Byte = (seq.getAndIncrement() and 0xFF).toByte()

    fun frame(opcode: Int, payload: ByteArray, dir: Int = 0xC0): ByteArray {
        val len = payload.size
        val out = ByteArray(8 + len)
        out[0] = 0xFE.toByte()
        out[1] = 0xDC.toByte()
        out[2] = 0xBA.toByte()
        out[3] = dir.toByte()
        out[4] = opcode.toByte()
        out[5] = ((len shr 8) and 0xFF).toByte()
        out[6] = (len and 0xFF).toByte()
        payload.copyInto(out, 7)
        out[7 + len] = 0xEF.toByte()
        return out
    }

    fun buildInitCommands(): List<ByteArray> = listOf(
        frame(0xC1, byteArrayOf(nextSeq(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())),
        frame(0x07, byteArrayOf(nextSeq(), 0xFF.toByte(), 0x00, 0x00, 0x00, 0x10)),
        frame(0xFF, byteArrayOf(nextSeq(), 0xFE.toByte(), 0x01, 0x1D)),
        frame(0xFF, byteArrayOf(nextSeq(), 0xFE.toByte(), 0x01, 0x14))
    )

    fun buildPollBattery(): ByteArray =
        frame(0xC1, byteArrayOf(nextSeq(), 0x00, 0x00, 0x00, 0x01))

    fun buildSetEqPreset(presetId: Int): ByteArray {
        val payload = ByteArray(15)
        payload[0] = nextSeq()
        payload[1] = 0xFF.toByte()
        payload[2] = 0x0C
        payload[3] = 0x04
        payload[4] = presetId.toByte()
        for (i in 5 until 15) payload[i] = 0x7F
        return frame(0x08, payload)
    }

    fun buildSetCustomEq(gains: List<Int>): ByteArray {
        val payload = ByteArray(15)
        payload[0] = nextSeq()
        payload[1] = 0xFF.toByte()
        payload[2] = 0x0C
        payload[3] = 0x04
        payload[4] = 0xFF.toByte()
        for (i in 0 until 10) {
            payload[5 + i] = gains.getOrElse(i) { 0 }.coerceIn(-6, 6).toByte()
        }
        return frame(0x08, payload)
    }

    fun buildSetBalance(value: Int): ByteArray =
        frame(0xC0, byteArrayOf(nextSeq(), 0x02, 0x0C, value.coerceIn(0, 100).toByte()))

    fun buildSetGameMode(enabled: Boolean): ByteArray =
        frame(0xC0, byteArrayOf(nextSeq(), 0x02, 0x05, if (enabled) 0x02 else 0x01))

    fun buildSetSleepMode(enabled: Boolean): ByteArray =
        frame(0xFF, byteArrayOf(nextSeq(), 0x10, 0x02, if (enabled) 0x01 else 0x00, 0x00))

    fun buildSetGesture(side: Int, gesture: Int, action: Int): ByteArray =
        frame(0xC0, byteArrayOf(nextSeq(), 0x04, 0x02, side.toByte(), gesture.toByte(), action.toByte()))

    fun buildSetPromptVolume(volume: Int): ByteArray =
        frame(0xFF, byteArrayOf(nextSeq(), 0x1D, 0x02, volume.coerceIn(0, 16).toByte(), 0x00))

    fun buildSetAutoPowerOff(minutes: Int): ByteArray {
        val v = if (minutes <= 0) byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0x00, 0x00)
        else byteArrayOf(0x00, minutes.toByte(), 0x00, 0x00)
        return frame(0xFF, byteArrayOf(nextSeq(), 0x14, 0x04) + v)
    }

    fun buildPowerOff(): ByteArray =
        frame(0xC0, byteArrayOf(nextSeq(), 0x02, 0x03, 0x01))

    class FrameReassembler {
        private val buf = ByteArrayOutputStream()

        fun feed(chunk: ByteArray): List<ByteArray> {
            buf.write(chunk)
            val data = buf.toByteArray()
            val frames = mutableListOf<ByteArray>()
            var pos = 0
            while (pos + 8 <= data.size) {
                if (data[pos] != 0xFE.toByte() || data[pos + 1] != 0xDC.toByte() || data[pos + 2] != 0xBA.toByte()) {
                    pos++
                    continue
                }
                val len = ((data[pos + 5].toInt() and 0xFF) shl 8) or (data[pos + 6].toInt() and 0xFF)
                val total = 8 + len
                if (pos + total > data.size) break
                if (data[pos + total - 1] == 0xEF.toByte()) {
                    frames += data.copyOfRange(pos, pos + total)
                    pos += total
                } else {
                    pos++
                }
            }
            buf.reset()
            if (pos < data.size) {
                buf.write(data, pos, data.size - pos)
            }
            return frames
        }
    }

    fun applyFrame(frame: ByteArray, state: Qt43State): Qt43State {
        if (frame.size < 8) return state
        val dir = frame[3].toInt() and 0xFF
        val cmd = frame[4].toInt() and 0xFF
        val pl = frame.copyOfRange(7, frame.size - 1)

        // EQ event (dir=0x80 cmd=0x09) or GET_SYS_INFO reply (dir=0x00 cmd=0x07)
        if ((dir == 0x80 && cmd == 0x09) || (dir == 0x00 && cmd == 0x07)) {
            val idx = findSubSequence(pl, byteArrayOf(0xFF.toByte(), 0x0C, 0x04))
            if (idx >= 0 && idx + 14 <= pl.size) {
                val presetId = pl[idx + 3].toInt() and 0xFF
                val gains = (0 until 10).map { pl[idx + 4 + it].toInt() }
                return state.copy(eqPresetId = presetId, eqGains = gains)
            }
        }

        // ADV / Status reply (dir=0x00 cmd=0xC1)
        if (dir == 0x00 && cmd == 0xC1 && pl.size >= 3) {
            var s = state
            val gMap = s.gestures.toMutableMap()
            var i = 2 // skip status (0x00) and seq
            while (i < pl.size) {
                val len = pl[i].toInt() and 0xFF
                if (len == 0 || i + 1 + len > pl.size) break
                val type = pl[i + 1].toInt() and 0xFF
                val value = pl.copyOfRange(i + 2, i + 1 + len)
                when (type) {
                    0x00 -> if (value.size >= 3) {
                        val l = value[0].toInt() and 0xFF
                        val r = value[1].toInt() and 0xFF
                        val c = value[2].toInt() and 0xFF
                        s = s.copy(
                            batteryLeft = if (l in 0..100) l else null,
                            batteryRight = if (r in 0..100) r else null,
                            batteryCase = if (c in 1..100) c else null
                        )
                    }
                    0x01 -> if (value.isNotEmpty()) {
                        s = s.copy(deviceName = String(value, Charsets.UTF_8))
                    }
                    0x02 -> {
                        var j = 0
                        while (j + 2 < value.size) {
                            val side = value[j].toInt() and 0xFF
                            val gest = value[j + 1].toInt() and 0xFF
                            val act = value[j + 2].toInt() and 0xFF
                            if (side in 1..2 && gest in 1..4) {
                                gMap[side to gest] = act
                            }
                            j += 3
                        }
                    }
                    0x05 -> if (value.isNotEmpty()) {
                        s = s.copy(gameMode = (value[0].toInt() and 0xFF) == 0x02)
                    }
                    0x0C -> if (value.isNotEmpty()) {
                        s = s.copy(balance = (value[0].toInt() and 0xFF).coerceIn(0, 100))
                    }
                }
                i += 1 + len
            }
            return s.copy(gestures = gMap)
        }

        // Custom command reply (dir=0x00 cmd=0xFF)
        if (dir == 0x00 && cmd == 0xFF && pl.size >= 4) {
            val item = pl[2].toInt() and 0xFF
            val len = pl[3].toInt() and 0xFF
            if (4 + len <= pl.size) {
                val valBytes = pl.copyOfRange(4, 4 + len)
                if (item == 0x1D && valBytes.isNotEmpty()) {
                    return state.copy(promptVolume = valBytes[0].toInt() and 0xFF)
                }
                if (item == 0x14 && valBytes.size >= 2) {
                    val mins = if (valBytes[0] == 0xFF.toByte()) 0 else (valBytes[1].toInt() and 0xFF)
                    return state.copy(autoPowerOffMinutes = mins)
                }
            }
        }

        return state
    }

    private fun findSubSequence(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
