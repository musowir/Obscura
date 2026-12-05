package com.obscura.gallery.core.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.obscura.gallery.data.model.EncryptedMedia
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Random

/**
 * Exercises 100,000 mutated JSON catalog inputs against Android's real org.json parser
 * + EncryptedMedia.parseCatalogSnapshotJson (A8).
 */
@RunWith(AndroidJUnit4::class)
class CatalogSnapshotFuzzInstrumentedTest {

    @Test
    fun fuzzCatalogSnapshotJsonWithRealOrgJson100k() {
        val rng = Random(0x0B5C05A8L)
        val seed = """[{"id":"id-1","blobFileName":"deadbeef","width":100,"height":100,"tags":["a","b"],"notes":"ok"}]"""

        for (i in 0 until 100_000) {
            val candidate = when (rng.nextInt(4)) {
                0 -> {
                    val chars = seed.toCharArray()
                    chars[rng.nextInt(chars.size)] = (32 + rng.nextInt(95)).toChar()
                    String(chars)
                }
                1 -> seed.substring(0, rng.nextInt(seed.length + 1))
                2 -> "[".repeat(1 + rng.nextInt(32)) + "]".repeat(1 + rng.nextInt(32))
                else -> String(ByteArray(1 + rng.nextInt(96)) { rng.nextInt().toByte() }, Charsets.UTF_8)
            }
            try {
                EncryptedMedia.parseCatalogSnapshotJson(candidate)
            } catch (_: Exception) {
                // Expected structured exception
            } catch (err: Throwable) {
                fail("Fatal throwable in parseCatalogSnapshotJson at $i: ${err.javaClass.name}")
            }
        }
    }
}
