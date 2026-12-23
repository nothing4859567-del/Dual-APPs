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
                background = glass()
                addView(ImageView(context).apply {
                    setImageDrawable(item.info?.loadIcon(packageManager) ?: packageManager.defaultActivityIcon)
                    alpha = if (item.frozen) 0.35f else 1f
                }, LinearLayout.LayoutParams(dp(52), dp(52)))
                addView(TextView(context).apply {
                    text = if (item.frozen) "${item.name} (frozen)" else item.name
                    textSize = 11f; maxLines = 2; gravity = Gravity.CENTER
                    if (item.pkg in favorites()) typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                })
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val log = applicationContext.getSharedPreferences("log", MODE_PRIVATE)
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            log.edit().putString("crash", e.stackTraceToString().take(1500)).commit()
            old?.uncaughtException(t, e)
        }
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
        root.addView(Button(this).apply {
            isAllCaps = false; text = "Settings"
            setOnClickListener { more() }
        })
        root.addView(Button(this).apply {
            isAllCaps = false
            fun label() = if (view.getBoolean("size", false)) "Sort: Size" else "Sort: Name"
            text = label()
            setOnClickListener {
                view.edit().putBoolean("size", !view.getBoolean("size", false)).apply()
                text = label()
                filter()
            }
        })
        root.addView(Button(this).apply {
            isAllCaps = false; text = "Status report"
            setOnClickListener { report() }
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
        val tabs = LinearLayout(this)
        listOf("All", "Favorite", "Frozen").forEachIndexed { n, name ->
            tabs.addView(Button(this).apply {
                text = name; isAllCaps = false; setTextColor(Color.WHITE); background = glass()
                setOnClickListener { tab = n; filter() }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(8), dp(4), dp(8)) })
        }
        root.addView(tabs)
        root.addView(GridView(this).apply {
            numColumns = 4; horizontalSpacing = dp(8); verticalSpacing = dp(8)
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, i, _ -> tap(shown[i]) }
            setOnItemLongClickListener { _, _, i, _ -> hold(shown[i]); true }
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        screen = root
        for (i in 0 until root.childCount) {
            val v = root.getChildAt(i)
            if (v is Button || v is EditText) {
                v.background = glass()
                (v as TextView).setTextColor(Color.WHITE)
                v.setPadding(dp(16), dp(8), dp(16), dp(8))
                (v.layoutParams as LinearLayout.LayoutParams).topMargin = dp(8)
            }
        }
    }

    override fun onResume() { super.onResume(); load(); gate() }

    override fun onPause() {
        super.onPause()
        if (!asking && screen?.visibility == View.VISIBLE) okAt = android.os.SystemClock.elapsedRealtime()
    }

    companion object { var okAt = 0L }
    private var screen: View? = null
    private var asking = false
    private val lock by lazy { getSharedPreferences("lock", MODE_PRIVATE) }

    private fun pinBox() = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    private fun gate() {
        val pin = lock.getString("pin", "")!!
        val fresh = okAt != 0L && android.os.SystemClock.elapsedRealtime() - okAt < 60000
        if (pin.isEmpty() || fresh) { screen?.visibility = View.VISIBLE; runShortcut(); return }
        if (asking) return
        asking = true
        screen?.visibility = View.INVISIBLE
        val box = pinBox()
        AlertDialog.Builder(this).setTitle("PIN din").setView(box).setCancelable(false)
            .setPositiveButton("OK") { _, _ ->
                asking = false
                if (box.text.toString() == pin) {
                    okAt = android.os.SystemClock.elapsedRealtime()
                    screen?.visibility = View.VISIBLE
                    runShortcut()
                } else { toast("Bhul PIN"); finish() }
            }.show()
    }

    private fun runShortcut() {
        val pkg = intent.getStringExtra("pkg") ?: return
        intent.removeExtra("pkg")
        if (pkg in frozen()) freeze(pkg, false)
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) toast("App paoa jay ni") else { startActivity(launch); finish() }
    }

    private fun size(info: ApplicationInfo?): Long {
        if (info == null) return 0
        return (listOf(info.sourceDir) + (info.splitSourceDirs ?: emptyArray()))
            .sumOf { File(it).length() } / 1048576
    }

    private fun shortcut(item: Item) {
        val manager = getSystemService(ShortcutManager::class.java)
        if (!manager.isRequestPinShortcutSupported) return toast("Ei launcher e shortcut hoy na")
        val icon = item.info?.loadIcon(packageManager) ?: packageManager.defaultActivityIcon
        val bitmap = android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, 192, 192)
        icon.draw(android.graphics.Canvas(bitmap))
        val open = Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("pkg", item.pkg)
        manager.requestPinShortcut(ShortcutInfo.Builder(this, item.pkg).setShortLabel(item.name)
            .setIcon(android.graphics.drawable.Icon.createWithBitmap(bitmap)).setIntent(open).build(), null)
    }

    private fun more() {
        val options = if (inside) arrayOf("PIN set", "Freeze all", "Unfreeze all", "Privacy") else arrayOf("PIN set")
        AlertDialog.Builder(this).setItems(options) { _, n ->
            if (n == 0) {
                val box = pinBox()
                AlertDialog.Builder(this).setTitle("Notun PIN (khali = lock off)").setView(box)
                    .setPositiveButton("Save") { _, _ ->
                        lock.edit().putString("pin", box.text.toString()).apply()
                        okAt = android.os.SystemClock.elapsedRealtime()
                    }.show()
            } else if (n == 1) {
                all.filter { !it.frozen && ((it.info?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) == 0 }
                    .forEach { freeze(it.pkg, true) }
            } else if (n == 2) {
                frozen().forEach { freeze(it, false) }
            } else {
                privacy()
            }
        }.show()
    }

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
        val fav = favorites()
        val sizes = if (view.getBoolean("size", false)) all.associate { it.pkg to size(it.info) } else emptyMap()
        shown = all.filter { it.name.contains(query, true) && (tab == 0 || tab == 1 && it.pkg in fav || tab == 2 && it.frozen) }.sortedWith(
            compareByDescending<Item> { it.pkg in fav }
                .thenByDescending { sizes[it.pkg] ?: 0L }
                .thenBy { it.name.lowercase() })
        adapter.notifyDataSetChanged()
    }

    private val view by lazy { getSharedPreferences("view", MODE_PRIVATE) }
    private fun favorites() = view.getStringSet("fav", emptySet())!!.toSet()

    private fun hold(item: Item) {
        val fav = item.pkg in favorites()
        val options = arrayOf(if (fav) "Favorite theke shorao" else "Favorite koro", "App info")
        AlertDialog.Builder(this).setTitle(item.name).setItems(options) { _, n ->
            if (n == 0) {
                view.edit().putStringSet("fav", if (fav) favorites() - item.pkg else favorites() + item.pkg).apply()
                filter()
            } else runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${item.pkg}")))
            }.onFailure { toast("App info khola gelo na") }
        }.show()
    }

    private var tab = 0

    private fun glass() = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0x22FFFFFF) }

    private fun privacy() {
        val a = admin(this)
        val labels = arrayOf("Clone app e screenshot bondho", "Copy-paste alada rakho", "Work caller ID bondho")
        val on = booleanArrayOf(dpm.getScreenCaptureDisabled(a), view.getBoolean("nocopy", false),
            dpm.getCrossProfileCallerIdDisabled(a))
        AlertDialog.Builder(this).setTitle("Privacy").setMultiChoiceItems(labels, on) { _, n, c ->
            when (n) {
                0 -> dpm.setScreenCaptureDisabled(a, c)
                1 -> {
                    val rule = android.os.UserManager.DISALLOW_CROSS_PROFILE_COPY_PASTE
                    if (c) dpm.addUserRestriction(a, rule) else dpm.clearUserRestriction(a, rule)
                    view.edit().putBoolean("nocopy", c).apply()
                }
                else -> dpm.setCrossProfileCallerIdDisabled(a, c)
            }
        }.setPositiveButton("OK", null).show()
    }

    private fun report() {
        val log = getSharedPreferences("log", MODE_PRIVATE)
        val allowed = dpm.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)
        val text = "MUSK Clone 1.5\n" +
            "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}\n" +
            "Profile: ${if (inside) "clone" else "main"}\nSetup allowed: $allowed\n" +
            "Install: ${log.getString("install", "-")}\nCrash: ${log.getString("crash", "-")}"
        AlertDialog.Builder(this).setTitle("Status").setMessage(text)
            .setPositiveButton("Copy") { _, _ ->
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("status", text))
                toast("Copy hoyeche")
            }.show()
    }

    private fun tap(item: Item) {
        if (!inside) { item.info?.let { send(it) }; return }
        if (item.frozen) {
            AlertDialog.Builder(this).setTitle(item.name)
                .setPositiveButton("Unfreeze") { _, _ -> freeze(item.pkg, false) }.show()
            return
        }
        val system = ((item.info?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) != 0
        val options = if (system) arrayOf("Open", "Freeze", "Shortcut") else arrayOf("Open", "Freeze", "Shortcut", "Remove")
        AlertDialog.Builder(this).setTitle("${item.name} (${size(item.info)} MB)").setItems(options) { _, n ->
            when (n) {
                0 -> packageManager.getLaunchIntentForPackage(item.pkg)?.let { startActivity(it) }
                1 -> freeze(item.pkg, true)
                2 -> shortcut(item)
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
