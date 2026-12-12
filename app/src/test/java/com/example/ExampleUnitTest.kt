package com.example

import com.example.audio.AudioPlayer
import com.example.command.CommandAction
import com.example.command.CommandExecutionContext
import com.example.command.CommandId
import com.example.command.DeviceDiagnosticsSnapshot
import com.example.command.PersianCommandProcessor
import com.example.tts.PersianTtsEngine
import com.example.tts.TinyAvaVoice
import com.example.ui.countTextWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ExampleUnitTest {

    private val processor = PersianCommandProcessor()

    @Test
    fun `normalizes Arabic characters, punctuation, digits, and ZWNJ`() {
        val raw = "  سلام! كـتابِ يادگاري، ساعت  چنده؟  "
        val normalized = PersianCommandProcessor.normalizePersianText(raw)
        assertEquals("سلام کتاب یادگاری ساعت چنده", normalized)
    }

    @Test
    fun `converts integers including thousands to Persian words accurately`() {
        assertEquals("دو هزار و چهل و هشت", PersianCommandProcessor.intToPersianWords(2048))
        assertEquals("هزار و بیست و چهار", PersianCommandProcessor.intToPersianWords(1024))
    }

    @Test
    fun `counts Persian words cleanly while keeping ZWNJ words intact`() {
        assertEquals(0, countTextWords("   "))
        assertEquals(0, countTextWords("؟ ، …"))
        assertEquals(5, countTextWords("من می‌روم به کتابخانه ؛ امروز!"))
    }

    @Test
    fun `recognizes all core Persian commands including RAM diagnostics`() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 14)
            set(Calendar.MINUTE, 25)
        }
        val ctx = CommandExecutionContext(
            nowCalendar = cal,
            lastAssistantResponse = "پاسخ قبلی من",
            deviceDiagnostics = DeviceDiagnosticsSnapshot(
                deviceModel = "Samsung Galaxy A26",
                androidVersion = "16",
                abi = "arm64-v8a",
                batteryPercent = 82,
                isCharging = false,
                modelsReady = true,
                missingModelsCount = 0,
                isAirplaneOrOffline = true,
                availableRamMb = 2048L,
            )
        )

        assertEquals(CommandId.GREETING, processor.process("سلام", ctx).commandId)
        assertEquals(CommandId.HELP, processor.process("راهنما", ctx).commandId)

        val stop = processor.process("توقف", ctx)
        assertEquals(CommandId.STOP, stop.commandId)
        assertEquals(CommandAction.STOP_ALL, stop.action)

        val repeat = processor.process("تکرار کن", ctx)
        assertEquals(CommandId.REPEAT, repeat.commandId)
        assertEquals("پاسخ قبلی من", repeat.spokenResponseFa)

        val time = processor.process("ساعت چنده؟", ctx)
        assertEquals(CommandId.TIME, time.commandId)
        assertTrue(time.spokenResponseFa.contains("چهارده"))
        assertTrue(time.spokenResponseFa.contains("بیست و پنج"))

        val status = processor.process("وضعیت دستگاه", ctx)
        assertEquals(CommandId.DEVICE_STATUS, status.commandId)
        assertTrue(status.spokenResponseFa.contains("arm64-v8a"))
        assertTrue(status.spokenResponseFa.contains("هشتاد و دو"))
        assertTrue(status.spokenResponseFa.contains("دو هزار و چهل و هشت مگابایت"))
    }

    @Test
    fun `tts constants enable Parisa, Mana, and Maya at 24 kHz mono`() {
        assertEquals(0L, PersianTtsEngine.VOICE_ID_PARISA)
        assertEquals(2L, PersianTtsEngine.VOICE_ID_MANA)
        assertEquals(3L, PersianTtsEngine.VOICE_ID_MAYA)
        assertEquals(TinyAvaVoice.PARISA, TinyAvaVoice.fromVoiceId(0L))
        assertEquals(TinyAvaVoice.MANA, TinyAvaVoice.fromVoiceId(2L))
        assertEquals(TinyAvaVoice.MAYA, TinyAvaVoice.fromVoiceId(3L))
        assertEquals(24000, PersianTtsEngine.OUTPUT_SAMPLE_RATE_HZ)
    }

    @Test
    fun `audio player clamps float samples to PCM16 range`() {
        val player = AudioPlayer()
        val pcm = player.floatToPcm16(floatArrayOf(-1.5f, 0f, 1.5f))
        assertEquals((-32767).toShort(), pcm[0])
        assertEquals(0.toShort(), pcm[1])
        assertEquals(32767.toShort(), pcm[2])
    }
}
