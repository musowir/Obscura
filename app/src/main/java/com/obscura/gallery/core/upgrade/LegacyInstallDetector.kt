package com.obscura.gallery.core.upgrade

import android.content.Context
import java.io.File

/**
 * Detects legacy v1 prototype installations and handles clean-slate reset
 * per Agent Brief §5 (P1-8).
 *
 * Per brief specification:
 * - "The owner confirmed no test data needs to be kept. Do not build a v1-to-v2 migration.
 *    Delete the v1 container and catalog code paths."
 * - "If an old v1 install is detected, the first run offers to erase it and set up a new vault."
 */
object LegacyInstallDetector {

    const val PREFS_NAME = "obscura_prefs"

    /**
     * Checks if a legacy v1 installation exists on the device.
     */
    fun isLegacyV1Detected(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return isLegacyV1Detected(
            filesDir = context.filesDir,
            noBackupDir = context.noBackupFilesDir,
            prefsContains = { prefs.contains(it) }
        )
    }

    fun isLegacyV1Detected(
        filesDir: File,
        noBackupDir: File,
        prefsContains: (String) -> Boolean
    ): Boolean {
        // If a v2 header already exists under noBackupFilesDir, it is a valid v2 vault
        val v2Header = File(noBackupDir, "vault_v2.header")
        if (v2Header.exists()) {
            return false
        }

        val vaultDir = File(filesDir, "vault")
        val legacyCatalog = File(vaultDir, "catalog.enc")
        val legacyDecoyCatalog = File(vaultDir, "decoy_catalog.enc")
        val legacyBlobsDir = File(vaultDir, "blobs")

        val hasLegacySalt = prefsContains("vault_salt")
        val hasLegacyHash = prefsContains("verification_hash")

        val hasLegacyCatalog = legacyCatalog.exists() || legacyDecoyCatalog.exists()
        val hasLegacyBlobs = legacyBlobsDir.exists() && (legacyBlobsDir.listFiles()?.isNotEmpty() == true)
        val hasLegacyAuth = hasLegacySalt || hasLegacyHash

        return hasLegacyCatalog || hasLegacyBlobs || hasLegacyAuth
    }

    /**
     * Erases all legacy v1 data completely, resetting to a clean first-run slate.
     */
    fun eraseLegacyV1Data(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return eraseLegacyV1Data(
            filesDir = context.filesDir,
            clearPrefs = {
                prefs.edit()
                    .remove("vault_salt")
                    .remove("verification_hash")
                    .remove("decoy_salt")
                    .remove("decoy_verification_hash")
                    .remove("wrapped_biometric_key")
                    .remove("biometric_iv")
                    .apply()
            }
        )
    }

    fun eraseLegacyV1Data(filesDir: File, clearPrefs: () -> Unit): Boolean {
        return try {
            // 1. Delete legacy files/vault directory
            val vaultDir = File(filesDir, "vault")
            if (vaultDir.exists()) {
                vaultDir.deleteRecursively()
            }

            // 2. Clear legacy preferences keys
            clearPrefs()

            true
        } catch (e: Exception) {
            false
        }
    }
}
