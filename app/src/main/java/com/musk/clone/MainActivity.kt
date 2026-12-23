package com.musk.clone

import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.*
import android.content.pm.*
import android.net.Uri
import android.os.Bundle
import android.widget.*
import androidx.core.content.FileProvider
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val dpm by lazy { getSystemService(DevicePolicyManager::class.java) }
    private val inside by lazy { dpm.isProfileOwnerApp(packageName) }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (inside) prepare(this)
        else packageManager.setComponentEnabledSetting(ComponentName(this, InstallActivity::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
    }

    override fun onResume() { super.onResume(); draw() }

    private fun draw() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 48, 32, 32) }
        fun button(label: String, click: () -> Unit) =
            box.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { click() } })
        box.addView(TextView(this).apply {
            text = if (inside) "Clone kora app" else "MUSK Clone"; textSize = 24f })
        if (inside) button("Profile muchhe felo") {
            AlertDialog.Builder(this).setMessage("Shob clone app ar data muchhe jabe")
                .setPositiveButton("Muchho") { _, _ -> dpm.wipeData(0) }
                .setNegativeButton("Na", null).show()
        } else button("Work profile setup") { setup() }

        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(launcher, 0).map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }.filter { it.packageName != packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
            .forEach { app ->
                val name = app.loadLabel(packageManager)
                button("$name") { if (inside) manage(app, "$name") else send(app) }
            }
        setContentView(ScrollView(this).apply { addView(box) })
    }

    private fun setup() {
        val action = DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE
        if (!dpm.isProvisioningAllowed(action))
            return toast("Setup kora jacche na. Age theke work profile thakte pare")
        startActivity(Intent(action).putExtra(
            DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME, admin(this)))
    }

    private fun manage(app: ApplicationInfo, name: String) {
        AlertDialog.Builder(this).setTitle(name)
            .setPositiveButton("Kholo") { _, _ ->
                packageManager.getLaunchIntentForPackage(app.packageName)?.let { startActivity(it) }
            }
            .setNegativeButton("Muchho") { _, _ ->
                if (app.flags and ApplicationInfo.FLAG_SYSTEM != 0) {
                    dpm.setApplicationHidden(admin(this), app.packageName, true); draw()
                } else startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}")))
            }.show()
    }

    private fun send(app: ApplicationInfo) {
        toast("Ready korchi...")
        thread {
            val result = runCatching {
                val intent = Intent("com.musk.clone.INSTALL").putExtra("pkg", app.packageName)
                if (app.flags and ApplicationInfo.FLAG_SYSTEM != 0) intent.putExtra("system", true)
                else {
                    val dir = File(cacheDir, "apks").apply { deleteRecursively(); mkdirs() }
                    val uris = (listOf(app.sourceDir) + (app.splitSourceDirs ?: emptyArray())).mapIndexed { n, path ->
                        val copy = File(path).copyTo(File(dir, "$n.apk"))
                        FileProvider.getUriForFile(this, "$packageName.files", copy)
                    }
                    val clip = ClipData.newRawUri("apk", uris[0])
                    uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                    intent.clipData = clip
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                intent
            }
            runOnUiThread {
                result.mapCatching { startActivity(it) }.onFailure { toast("Age work profile setup ba on korun") }
            }
        }
    }
}
