package com.example

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.example.memory.MemoryManager
import com.example.model.OfflineModelStore
import com.example.tts.PersianTtsEngine
import com.example.tts.TinyAvaVoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `app name matches Persian offline assistant title and supports Android 6 plus`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("آوایار", appName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            assertEquals(23, context.applicationInfo.minSdkVersion)
        }
    }

    @Test
    fun `manifest declares RECORD_AUDIO and excludes INTERNET permission`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val permissions = pkgInfo.requestedPermissions?.toList().orEmpty()
        assertTrue(permissions.contains(Manifest.permission.RECORD_AUDIO))
        assertFalse(permissions.contains(Manifest.permission.INTERNET))
        assertFalse(permissions.contains(Manifest.permission.ACCESS_NETWORK_STATE))
    }

    @Test
    fun `offline model manifest uses Shenava-Rizeh and matches browser-renamed downloads`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = OfflineModelStore(context)
        val specs = store.loadManifestSpecs()
        assertFalse(specs.any { it.relativePath.contains("nemotron", ignoreCase = true) })
        assertTrue(specs.any { it.relativePath == "shenava-fa/model.onnx" })
        assertTrue(specs.any { it.relativePath == "shenava-fa/tokens.txt" })
        assertTrue(specs.any { it.relativePath == "tiny-ava/tiny-ava-v2.onnx" })
        assertTrue(specs.any { it.relativePath == "vad/silero_vad.onnx" })
        assertTrue(specs.all { it.downloadUrl.startsWith("https://") })

        val dupAsr = store.matchManifestSpec(specs, "model (1).onnx", null)
        assertNotNull(dupAsr)
        assertEquals("shenava-fa/model.onnx", dupAsr?.relativePath)

        val dupTts = store.matchManifestSpec(specs, "tiny-ava-v2 (2).onnx", null)
        assertNotNull(dupTts)
        assertEquals("tiny-ava/tiny-ava-v2.onnx", dupTts?.relativePath)

        val licenses = context.assets.list("licenses")?.toList().orEmpty()
        assertTrue(licenses.contains("TINY_AVA_MODEL_CC_BY_4_0.txt"))
        assertTrue(licenses.contains("SHERPA_ONNX_APACHE_2_0.txt"))
        assertTrue(licenses.contains("SHENAVA_RIZEH_APACHE_2_0.txt"))
        assertFalse(licenses.contains("NEMOTRON_FARSI_OPENMDW_1_1.txt"))
    }

    @Test
    fun `memory manager returns safe snapshot and bounded ORT thread count`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val snapshot = MemoryManager(context).captureSnapshot()
        assertTrue(snapshot.totalRamMb > 0L)
        assertTrue(snapshot.recommendedOrtThreads in 1..2)
    }

    @Test
    fun `tts engine configures Parisa, Mana, and Maya at 24 kHz`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = OfflineModelStore(context)
        val engine = PersianTtsEngine(store, MemoryManager(context))
        assertEquals(0L, engine.resolveVoiceId(TinyAvaVoice.PARISA))
        assertEquals(2L, engine.resolveVoiceId(TinyAvaVoice.MANA))
        assertEquals(3L, engine.resolveVoiceId(TinyAvaVoice.MAYA))
        assertEquals(24000, PersianTtsEngine.OUTPUT_SAMPLE_RATE_HZ)

        engine.loadModelConfigJson("""{"voices":{"Parisa":0,"Mana":2,"Maya":3}}""")
        assertEquals(0L, engine.resolveVoiceId(TinyAvaVoice.PARISA))
        assertEquals(2L, engine.resolveVoiceId(TinyAvaVoice.MANA))
        assertEquals(3L, engine.resolveVoiceId(TinyAvaVoice.MAYA))
    }
}
