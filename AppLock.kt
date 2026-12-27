package com.example.mira

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal

// App lock: choose which apps need a fingerprint, face or Mira's voice before they open.
private fun MainActivity.lockPrefs() = getSharedPreferences("applock", 0)

fun MainActivity.appLockSettings() {
    val pm = packageManager
    val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        .filter { it.first != packageName }
        .distinctBy { it.first }
        .sortedBy { it.second.lowercase() }
    val locked = lockPrefs().getStringSet("pkgs", emptySet())!!.toMutableSet()
    val checked = BooleanArray(apps.size) { apps[it].first in locked }
    AlertDialog.Builder(this)
        .setTitle(t("ऐप लॉक", "ऐप लॉक", "App lock"))
        .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, i, on ->
            checked[i] = on
        }
        .setPositiveButton(t("सेव", "सेव", "Save")) { _, _ ->
            val set = apps.indices.filter { checked[it] }.map { apps[it].first }.toSet()
            lockPrefs().edit().putStringSet("pkgs", set).apply()
        }
        .setNegativeButton("✗", null).show()
}

fun lockedPackages(context: android.content.Context): Set<String> =
    context.getSharedPreferences("applock", 0).getStringSet("pkgs", emptySet()) ?: emptySet()

fun unlockedRecently(context: android.content.Context, pkg: String): Boolean {
    val at = context.getSharedPreferences("applock", 0).getLong("u_$pkg", 0L)
    return System.currentTimeMillis() - at < 30_000L
}

fun markUnlocked(context: android.content.Context, pkg: String) {
    context.getSharedPreferences("applock", 0).edit().putLong("u_$pkg", System.currentTimeMillis()).apply()
}

// Shown in front of a locked app. Fingerprint or face first, then Mira's voice check.
class LockActivity : Activity() {
    private var pkg = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pkg = intent.getStringExtra("pkg") ?: run { finish(); return }
        val prompt = BiometricPrompt.Builder(this)
            .setTitle("Mira ऐप लॉक")
            .setDescription(pkg)
            .setNegativeButton("Voice", mainExecutor) { _, _ -> voiceFallback() }
            .build()
        prompt.authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                markUnlocked(this@LockActivity, pkg)
                finish()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                voiceFallback()
            }
        })
    }

    // Mira's own voice check, if a voice has been saved
    private fun voiceFallback() {
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("unlock_pkg", pkg))
        finish()
    }
}
