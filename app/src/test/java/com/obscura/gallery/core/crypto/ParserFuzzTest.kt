package com.obscura.gallery.core.crypto

import com.obscura.gallery.data.model.EncryptedMedia
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random

/**
 * Deterministic fuzzing harness executing 100,000 mutated inputs per untrusted parser (A8):
 * 1. VaultKeyHeader.deserialize
 * 2. StreamingContainerV2 decrypt reader
 * 3. VaultBackupManager.restoreEncryptedBackup
 * 4. Catalog snapshot JSON validator
 */
class ParserFuzzTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    companion object {
        private const val FUZZ_ITERATIONS = 100_000
    }

    private fun mutateBytes(seed: ByteArray, rng: Random, allowGrowth: Boolean = true): ByteArray {
        return when (rng.nextInt(5)) {
            0 -> {
                if (seed.isEmpty()) return ByteArray(rng.nextInt(16)) { rng.nextInt().toByte() }
                seed.copyOf().also { copy ->
                    val flips = 1 + rng.nextInt(4)
                    repeat(flips) {
                        val idx = rng.nextInt(copy.size)
                        copy[idx] = (copy[idx].toInt() xor (1 shl rng.nextInt(8))).toByte()
                    }
                }
            }
            1 -> {
                if (seed.isEmpty()) ByteArray(0)
                else seed.copyOfRange(0, rng.nextInt(seed.size + 1))
            }
            2 -> {
                // Inject hostile integer length prefix (0x7FFFFFFF / -1 / huge length)
                val out = if (seed.isEmpty()) ByteArray(32) else seed.copyOf()
                if (out.size >= 8) {
                    val pos = rng.nextInt(out.size - 4)
                    val hostile = intArrayOf(Int.MAX_VALUE, -1, 0, 1_000_000_000, Int.MIN_VALUE)[rng.nextInt(5)]
                    out[pos] = (hostile shr 24).toByte()
                    out[pos + 1] = (hostile shr 16).toByte()
                    out[pos + 2] = (hostile shr 8).toByte()
                    out[pos + 3] = hostile.toByte()
                }
                out
            }
            3 -> {
                ByteArray(rng.nextInt(128)) { rng.nextInt().toByte() }
            }
            else -> {
                if (!allowGrowth) seed.copyOf()
                else {
                    val extra = ByteArray(1 + rng.nextInt(32)) { rng.nextInt().toByte() }
                    seed + extra
                }
            }
        }
    }

    @Test
    fun fuzzVaultKeyHeaderDeserialize100k() {
        val rng = Random(0x0B5C01A8L)
        val fastParams = Argon2KeyDerivation.Argon2Params(1, 16, 1)
        val (validHeader, vmk) = VaultKeyHeader.createNewVault("123456".toCharArray(), null, fastParams)
        vmk.fill(0)
        val seed = VaultKeyHeader.serialize(validHeader)

        for (i in 0 until FUZZ_ITERATIONS) {
            val mutated = mutateBytes(seed, rng)
            try {
                VaultKeyHeader.deserialize(mutated)
            } catch (_: Exception) {
                // Expected structured parsing error for invalid/truncated/out-of-bounds headers
            } catch (err: Throwable) {
                fail("Uncaught fatal throwable in VaultKeyHeader.deserialize at iteration $i: ${err.javaClass.name}: ${err.message}")
            }
        }
    }

    @Test
    fun fuzzStreamingContainerV2Reader100k() {
        val rng = Random(0x0B5C02A8L)
        val key = ByteArray(32) { (it + 3).toByte() }
        val mediaId = "fuzz-media-id"
        val encOut = ByteArrayOutputStream()
        StreamingContainerV2.createEncryptingStream(encOut, key, mediaId).use {
            it.write("OBSCURA_VALID_PLAINTEXT_PAYLOAD".toByteArray())
        }
        val seed = encOut.toByteArray()
        val buf = ByteArray(256)

        for (i in 0 until FUZZ_ITERATIONS) {
            val mutated = mutateBytes(seed, rng)
            try {
                StreamingContainerV2.createDecryptingStream(ByteArrayInputStream(mutated), key, mediaId).use { dec ->
                    while (dec.read(buf) != -1) {
                        // Drain cleanly
                    }
                }
            } catch (_: Exception) {
                // Expected IOException / GeneralSecurityException on corrupted ciphertext/header
            } catch (err: Throwable) {
                fail("Uncaught fatal throwable in StreamingContainerV2 at iteration $i: ${err.javaClass.name}: ${err.message}")
            }
        }
    }

    @Test
    fun fuzzBackupRestoreReader100k() {
        val rng = Random(0x0B5C03A8L)
        val fastParams = Argon2KeyDerivation.Argon2Params(1, 16, 1)
        val srcDir = tempFolder.newFolder("fuzz_backup_src").apply {
            File(this, VaultContainerManager.BLOBS_DIR_NAME).mkdirs()
        }
        val dstDir = tempFolder.newFolder("fuzz_backup_dst")
        val vmk = ByteArray(32) { (it + 9).toByte() }
        val key = VaultBackupManager.generateRecoveryKeyDisplay()
        val out = ByteArrayOutputStream()
        VaultBackupManager.exportEncryptedBackup(srcDir, vmk, key, out)
        val seed = out.toByteArray()
        val newPass = "654321".toCharArray()

        for (i in 0 until FUZZ_ITERATIONS) {
            val mutated = mutateBytes(seed, rng)
            val keyToTry = if (rng.nextInt(10) == 0) "INVALID-KEY" else key
            try {
                val returnedVmk = VaultBackupManager.restoreEncryptedBackup(
                    backupIn = ByteArrayInputStream(mutated),
                    recoveryKeyFormatted = keyToTry,
                    targetVaultDir = dstDir,
                    newPasscode = newPass,
                    params = fastParams
                )
                returnedVmk.fill(0)
            } catch (_: Exception) {
                // Expected clean failure on malformed backup stream / invalid recovery key
            } catch (err: Throwable) {
                fail("Uncaught fatal throwable in VaultBackupManager.restoreEncryptedBackup at iteration $i: ${err.javaClass.name}: ${err.message}")
            }
        }
    }

    @Test
    fun fuzzCatalogSnapshotValidator100k() {
        val rng = Random(0x0B5C04A8L)
        val validJson = """[{"id":"id-1","blobFileName":"deadbeef","width":100,"height":100,"tags":["a","b"],"notes":"ok"}]"""

        for (i in 0 until FUZZ_ITERATIONS) {
            val candidate = when (rng.nextInt(5)) {
                0 -> {
                    val chars = validJson.toCharArray()
                    chars[rng.nextInt(chars.size)] = (32 + rng.nextInt(95)).toChar()
                    String(chars)
                }
                1 -> validJson.substring(0, rng.nextInt(validJson.length + 1))
                2 -> "[".repeat(1 + rng.nextInt(64)) + """{"id":"x"}""" + "]".repeat(1 + rng.nextInt(64))
                3 -> {
                    val raw = ByteArray(1 + rng.nextInt(96)) { rng.nextInt().toByte() }
                    String(raw, Charsets.UTF_8)
                }
                else -> """{"notAnArray":true,"n":${rng.nextInt()}}"""
            }
            try {
                EncryptedMedia.validateSnapshotJsonStructure(candidate)
            } catch (_: Exception) {
                // Expected clean validation error
            } catch (err: Throwable) {
                fail("Uncaught fatal throwable in validateSnapshotJsonStructure at iteration $i: ${err.javaClass.name}: ${err.message}")
            }
        }
        assertTrue(true)
    }
}
