package com.musk.clone

import android.app.*
import android.app.admin.DevicePolicyManager
import android.content.*
import android.content.pm.PackageInstaller
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlin.concurrent.thread

class InstallActivity : Activity() {
    private val done = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION ->
                    @Suppress("DEPRECATION") startActivity(i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
                PackageInstaller.STATUS_SUCCESS -> end("Clone hoyeche")
                else -> end("Clone hoy ni: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
            }
        }
    }

    private fun end(s: String) { getSharedPreferences("log", MODE_PRIVATE).edit().putString("install", s).apply(); Toast.makeText(this, s, Toast.LENGTH_LONG).show(); finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(this, done, IntentFilter("com.musk.clone.DONE"),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        val pkg = intent.getStringExtra("pkg") ?: return finish()
        AlertDialog.Builder(this).setMessage("$pkg clone korben?").setCancelable(false)
            .setPositiveButton("Clone") { _, _ -> install(pkg) }
            .setNegativeButton("Na") { _, _ -> finish() }.show()
    }

    private fun install(pkg: String) {
        if (intent.getBooleanExtra("system", false)) {
            val dpm = getSystemService(DevicePolicyManager::class.java)
            runCatching {
                dpm.enableSystemApp(admin(this), pkg)
                dpm.setApplicationHidden(admin(this), pkg, false)
            }.onSuccess { end("Clone hoyeche") }.onFailure { end("Clone hoy ni") }
            return
        }
        val clip = intent.clipData ?: return finish()
        thread {
            runCatching {
                val installer = packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(pkg)
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    for (n in 0 until clip.itemCount) {
                        contentResolver.openInputStream(clip.getItemAt(n).uri)!!.use { input ->
                            session.openWrite("$n.apk", 0, -1).use { out -> input.copyTo(out); session.fsync(out) }
                        }
                    }
                    val callback = PendingIntent.getBroadcast(this, id,
                        Intent("com.musk.clone.DONE").setPackage(packageName),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                    session.commit(callback.intentSender)
                }
            }.onFailure { e -> runOnUiThread { end("Clone hoy ni: ${e.message}") } }
        }
    }

    override fun onDestroy() { unregisterReceiver(done); super.onDestroy() }
}
