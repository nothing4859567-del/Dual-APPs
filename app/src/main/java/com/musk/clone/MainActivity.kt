package com.musk.clone

import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.*
import android.content.pm.*
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.*
import android.view.*
import android.widget.*
import androidx.core.content.FileProvider
import java.io.File
import kotlin.concurrent.thread

private class Item(val name: String, val pkg: String, val info: ApplicationInfo?, val frozen: Boolean)

class MainActivity : Activity() {
    private val dpm by lazy { getSystemService(DevicePolicyManager::class.java) }
    private val inside by lazy { dpm.isProfileOwnerApp(packageName) }
    private val prefs by lazy { getSharedPreferences("frozen", MODE_PRIVATE) }
    private var all = listOf<Item>()
    private var shown = listOf<Item>()
    private var query = ""

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun frozen() = prefs.getStringSet("f", emptySet())!!.toSet()

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val item = shown[i]
            return LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(10), dp(4), dp(10))
                addView(ImageView(context).apply {
                    setImageDrawable(item.info?.loadIcon(packageManager) ?: packageManager.defaultActivityIcon)
                    alpha = if (item.frozen) 0.35f else 1f
                }, LinearLayout.LayoutParams(dp(52), dp(52)))
                addView(TextView(context).apply {
                    text = if (item.frozen) "${item.name} (frozen)" else item.name
                    textSize = 11f; maxLines = 2; gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                })
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (inside) prepare(this)
        else packageManager.setComponentEnabledSetting(ComponentName(this, InstallActivity::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), 0)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0A4D4A.toInt(), 0xFF0B2540.toInt(), 0xFF123A7A.toInt()))
        }
        root.addView(TextView(this).apply {
            text = if (inside) "Clone apps" else "MUSK Clone"
            textSize = 28f; setTextColor(Color.WHITE)
        })
        root.addView(TextView(this).apply {
            text = if (inside) "App chapun: open, freeze, remove" else "App chapun: clone"
            setTextColor(0xB3FFFFFF.toInt())
        })
        root.addView(Button(this).apply {
            isAllCaps = false
            text = if (inside) "Profile muchhe felo" else "Work profile setup"
            setOnClickListener { if (inside) wipe() else setup() }
        })
        root.addView(EditText(this).apply {
            hint = "Search app"; isSingleLine = true
            setTextColor(Color.WHITE); setHintTextColor(0x80FFFFFF.toInt())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s.toString(); filter() }
            })
        })
        root.addView(GridView(this).apply {
            numColumns = 4
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, i, _ -> tap(shown[i]) }
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); load() }

    private fun load() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val visible = packageManager.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }
        val off = if (inside) frozen() else emptySet()
        all = (visible + off).distinct().filter { it != packageName }.map { pkg ->
            val info = runCatching {
                packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            }.getOrNull()
            Item(info?.loadLabel(packageManager)?.toString() ?: pkg, pkg, info, pkg in off)
        }.sortedBy { it.name.lowercase() }
        filter()
    }

    private fun filter() {
        shown = all.filter { it.name.contains(query, true) }
        adapter.notifyDataSetChanged()
    }

    private fun tap(item: Item) {
        if (!inside) { item.info?.let { send(it) }; return }
        if (item.frozen) {
            AlertDialog.Builder(this).setTitle(item.name)
                .setPositiveButton("Unfreeze") { _, _ -> freeze(item.pkg, false) }.show()
            return
        }
        val system = ((item.info?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) != 0
        val options = if (system) arrayOf("Open", "Freeze") else arrayOf("Open", "Freeze", "Remove")
        AlertDialog.Builder(this).setTitle(item.name).setItems(options) { _, n ->
            when (n) {
                0 -> packageManager.getLaunchIntentForPackage(item.pkg)?.let { startActivity(it) }
                1 -> freeze(item.pkg, true)
                else -> startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${item.pkg}")))
            }
        }.show()
    }

    private fun freeze(pkg: String, on: Boolean) {
        if (dpm.setApplicationHidden(admin(this), pkg, on)) {
            prefs.edit().putStringSet("f", if (on) frozen() + pkg else frozen() - pkg).apply()
        } else toast("Hoy ni")
        load()
    }

    private fun wipe() {
        AlertDialog.Builder(this).setMessage("Shob clone app ar data muchhe jabe")
            .setPositiveButton("Muchho") { _, _ -> dpm.wipeData(0) }
            .setNegativeButton("Na", null).show()
    }

    private fun setup() {
        val action = DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE
        if (!dpm.isProvisioningAllowed(action))
            return toast("Setup kora jacche na. Age theke work profile thakte pare")
        startActivityForResult(Intent(action).putExtra(
            DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME, admin(this)), 1)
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
