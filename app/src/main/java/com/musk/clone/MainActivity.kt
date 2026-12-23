package com.musk.clone

import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.FileProvider
import java.io.File
import kotlin.concurrent.thread

private class Item(val name: String, val pkg: String, val info: ApplicationInfo?, val frozen: Boolean)

class MainActivity : Activity() {
    companion object {
        var okAt = 0L
        val queue = mutableListOf<String>()
    }

    private val dpm by lazy { getSystemService(DevicePolicyManager::class.java) }
    private val inside by lazy { dpm.isProfileOwnerApp(packageName) }
    private val opts by lazy { getSharedPreferences("view", MODE_PRIVATE) }
    private val frozenStore by lazy { getSharedPreferences("frozen", MODE_PRIVATE) }
    private val lock by lazy { getSharedPreferences("lock", MODE_PRIVATE) }
    private val log by lazy { getSharedPreferences("log", MODE_PRIVATE) }

    private var all = listOf<Item>()
    private var shown = listOf<Item>()
    private var cloned = setOf<String>()
    private val picked = mutableSetOf<String>()
    private var selecting = false
    private var query = ""
    private var tab = 0
    private var busy = false
    private var asking = false
    private var screen: View? = null
    private var action: Button? = null
    private var count: TextView? = null

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun frozen() = frozenStore.getStringSet("f", emptySet())!!.toSet()
    private fun favorites() = opts.getStringSet("fav", emptySet())!!.toSet()
    private fun system(info: ApplicationInfo?) = ((info?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) != 0

    private fun card(color: Int) = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(color) }

    private fun button(label: String, click: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setTextColor(Color.WHITE); background = card(0x26FFFFFF)
        setOnClickListener { click() }
    }

    private fun weighted() = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int): Any = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val item = shown[i]
            return LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(10), dp(4), dp(10))
                background = card(if (item.pkg in picked) 0x884FE3D0.toInt() else 0x1AFFFFFF)
                addView(ImageView(context).apply {
                    setImageDrawable(item.info?.loadIcon(packageManager) ?: packageManager.defaultActivityIcon)
                    alpha = if (item.frozen) 0.35f else 1f
                }, LinearLayout.LayoutParams(dp(50), dp(50)))
                addView(TextView(context).apply {
                    text = item.name
                    textSize = 11f; setLines(2); gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                    if (item.pkg in favorites()) typeface = Typeface.DEFAULT_BOLD
                })
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = applicationContext.getSharedPreferences("log", MODE_PRIVATE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            store.edit().putString("crash", e.stackTraceToString().take(1500)).commit()
            previous?.uncaughtException(t, e)
        }
        if (inside) prepare(this)
        else {
            packageManager.setComponentEnabledSetting(ComponentName(this, InstallActivity::class.java),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            File(cacheDir, "apks").deleteRecursively()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(18), dp(14), dp(8))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0A4D4A.toInt(), 0xFF0B2540.toInt(), 0xFF123A7A.toInt()))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF14B8A6.toInt(), 0xFF2563EB.toInt())).apply { cornerRadius = dp(26).toFloat() }
        }
        header.addView(TextView(this).apply {
            text = if (inside) "Clone Space" else "MUSK Clone"
            textSize = 26f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        })
        count = TextView(this).apply { setTextColor(Color.WHITE) }
        header.addView(count)
        root.addView(header)

        root.addView(EditText(this).apply {
            hint = "Search app"; isSingleLine = true; background = card(0x26FFFFFF)
            setTextColor(Color.WHITE); setHintTextColor(0x99FFFFFF.toInt())
            setPadding(dp(18), dp(12), dp(18), dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s.toString(); filter() }
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val tabs = LinearLayout(this)
        val names = listOf("All", "Favorite", if (inside) "Frozen" else "Cloned")
        names.forEachIndexed { n, name -> tabs.addView(button(name) { tab = n; filter() }, weighted()) }
        root.addView(tabs)

        val tools = LinearLayout(this)
        val sorts = listOf("Name", "Size", "New")
        val sort = button("Sort: " + sorts[opts.getInt("sort", 0)]) {}
        sort.setOnClickListener {
            val n = (opts.getInt("sort", 0) + 1) % 3
            opts.edit().putInt("sort", n).apply()
            sort.text = "Sort: " + sorts[n]
            filter()
        }
        tools.addView(sort, weighted())
        tools.addView(button("Select") {
            selecting = !selecting; picked.clear(); filter()
        }, weighted())
        tools.addView(button("Settings") { settings() }, weighted())
        root.addView(tools)

        root.addView(GridView(this).apply {
            numColumns = 4; horizontalSpacing = dp(8); verticalSpacing = dp(8)
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, i, _ -> tap(shown[i]) }
            setOnItemLongClickListener { _, _, i, _ -> hold(shown[i]); true }
        }, LinearLayout.LayoutParams(-1, 0, 1f))

        action = button("") { batch() }
        root.addView(action)
        setContentView(root)
        screen = root
    }

    override fun onResume() { super.onResume(); load(); gate() }

    override fun onPause() {
        super.onPause()
        if (!asking && screen?.visibility == View.VISIBLE) okAt = SystemClock.elapsedRealtime()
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
        }
        if (!inside) cloned = runCatching {
            val apps = getSystemService(LauncherApps::class.java)
            val others = apps.profiles.filter { it != Process.myUserHandle() }
            all.map { it.pkg }.filter { pkg -> others.any { apps.getActivityList(pkg, it).isNotEmpty() } }.toSet()
        }.getOrDefault(emptySet())
        filter()
    }

    private fun size(info: ApplicationInfo?): Long {
        if (info == null) return 0
        return (listOf(info.sourceDir) + (info.splitSourceDirs ?: emptyArray()))
            .sumOf { File(it).length() } / 1048576
    }

    private fun installed(pkg: String) =
        runCatching { packageManager.getPackageInfo(pkg, 0).firstInstallTime }.getOrDefault(0L)

    private fun filter() {
        val fav = favorites()
        val sort = opts.getInt("sort", 0)
        val keys = when (sort) {
            1 -> all.associate { it.pkg to size(it.info) }
            2 -> all.associate { it.pkg to installed(it.pkg) }
            else -> emptyMap()
        }
        shown = all.filter {
            it.name.contains(query, true) && (tab == 0 || tab == 1 && it.pkg in fav ||
                tab == 2 && (if (inside) it.frozen else it.pkg in cloned))
        }.sortedWith(compareByDescending<Item> { it.pkg in fav }
            .thenByDescending { keys[it.pkg] ?: 0L }
            .thenBy { it.name.lowercase() })
        count?.text = "${shown.size} apps" + if (inside) ", ${frozen().size} frozen" else ", ${cloned.size} cloned"
        action?.visibility = if (selecting) View.VISIBLE else View.GONE
        action?.text = "${picked.size} selected: " + if (inside) "Action" else "Clone"
        adapter.notifyDataSetChanged()
    }

    private fun tap(item: Item) {
        if (selecting) {
            if (!picked.add(item.pkg)) picked.remove(item.pkg)
            filter()
        } else if (!inside) {
            queue.clear(); queue.add(item.pkg); next()
        } else if (item.frozen) {
            freeze(item.pkg, false); load()
        } else {
            val launch = packageManager.getLaunchIntentForPackage(item.pkg)
            if (launch == null) toast("App khola gelo na") else startActivity(launch)
        }
    }

    private fun hold(item: Item) {
        val fav = item.pkg in favorites()
        val options = mutableListOf(if (fav) "Favorite theke shorao" else "Favorite koro", "App info")
        if (inside) {
            options.add(if (item.frozen) "Unfreeze" else "Freeze")
            options.add("Shortcut")
            if (!system(item.info)) options.add("Remove")
        }
        AlertDialog.Builder(this).setTitle("${item.name} (${size(item.info)} MB)")
            .setItems(options.toTypedArray()) { _, n ->
                when (options[n]) {
                    "App info" -> runCatching {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${item.pkg}")))
                    }.onFailure { toast("App info khola gelo na") }
                    "Freeze", "Unfreeze" -> { freeze(item.pkg, !item.frozen); load() }
                    "Shortcut" -> shortcut(item)
                    "Remove" -> startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${item.pkg}")))
                    else -> {
                        opts.edit().putStringSet("fav", if (fav) favorites() - item.pkg else favorites() + item.pkg).apply()
                        filter()
                    }
                }
            }.show()
    }

    private fun batch() {
        if (picked.isEmpty()) return toast("Age app select korun")
        val list = picked.toList()
        fun done() { picked.clear(); selecting = false; load() }
        if (!inside) {
            queue.clear(); queue.addAll(list); done(); next()
            return
        }
        AlertDialog.Builder(this).setItems(arrayOf("Freeze", "Unfreeze", "Favorite")) { _, n ->
            if (n == 2) opts.edit().putStringSet("fav", favorites() + list).apply()
            else list.forEach { freeze(it, n == 0) }
            done()
        }.show()
    }

    private fun freeze(pkg: String, on: Boolean) {
        if (dpm.setApplicationHidden(admin(this), pkg, on))
            frozenStore.edit().putStringSet("f", if (on) frozen() + pkg else frozen() - pkg).apply()
        else toast("Hoy ni: $pkg")
    }

    private fun next() {
        if (inside || busy || queue.isEmpty()) return
        val pkg = queue.removeAt(0)
        val app = all.find { it.pkg == pkg }?.info ?: return
        busy = true
        toast("Ready korchi... baki ${queue.size}")
        thread {
            val result = runCatching {
                val intent = Intent("com.musk.clone.INSTALL").putExtra("pkg", pkg)
                if (system(app)) intent.putExtra("system", true)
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
                busy = false
                result.mapCatching { startActivity(it) }.onFailure {
                    queue.clear()
                    log.edit().putString("install", "Pathano jay ni: ${it.message}").apply()
                    toast("Age work profile setup ba on korun")
                }
            }
        }
    }

    private fun pinBox() = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    private fun gate() {
        val pin = lock.getString("pin", "")!!
        val fresh = okAt != 0L && SystemClock.elapsedRealtime() - okAt < 60000
        if (pin.isEmpty() || fresh) { unlocked(); return }
        if (asking) return
        asking = true
        screen?.visibility = View.INVISIBLE
        val box = pinBox()
        AlertDialog.Builder(this).setTitle("PIN din").setView(box).setCancelable(false)
            .setPositiveButton("OK") { _, _ ->
                asking = false
                if (box.text.toString() == pin) { okAt = SystemClock.elapsedRealtime(); unlocked() }
                else { toast("Bhul PIN"); finish() }
            }.show()
    }

    private fun unlocked() {
        screen?.visibility = View.VISIBLE
        val pkg = intent.getStringExtra("pkg")
        if (pkg == null) { next(); return }
        intent.removeExtra("pkg")
        if (pkg in frozen()) freeze(pkg, false)
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) toast("App paoa jay ni") else { startActivity(launch); finish() }
    }

    private fun shortcut(item: Item) {
        val manager = getSystemService(ShortcutManager::class.java)
        if (!manager.isRequestPinShortcutSupported) return toast("Ei launcher e shortcut hoy na")
        val icon = item.info?.loadIcon(packageManager) ?: packageManager.defaultActivityIcon
        val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, 192, 192)
        icon.draw(Canvas(bitmap))
        val open = Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("pkg", item.pkg)
        manager.requestPinShortcut(ShortcutInfo.Builder(this, item.pkg).setShortLabel(item.name)
            .setIcon(Icon.createWithBitmap(bitmap)).setIntent(open).build(), null)
    }

    private fun settings() {
        val options = mutableListOf("PIN set", "Status report")
        if (inside) options.addAll(listOf("Freeze all", "Unfreeze all", "Privacy", "Profile muchhe felo"))
        else options.add("Work profile setup")
        AlertDialog.Builder(this).setItems(options.toTypedArray()) { _, n ->
            when (options[n]) {
                "PIN set" -> {
                    val box = pinBox()
                    AlertDialog.Builder(this).setTitle("Notun PIN (khali = lock off)").setView(box)
                        .setPositiveButton("Save") { _, _ ->
                            lock.edit().putString("pin", box.text.toString()).apply()
                            okAt = SystemClock.elapsedRealtime()
                        }.show()
                }
                "Status report" -> report()
                "Freeze all" -> { all.filter { !it.frozen && !system(it.info) }.forEach { freeze(it.pkg, true) }; load() }
                "Unfreeze all" -> { frozen().forEach { freeze(it, false) }; load() }
                "Privacy" -> privacy()
                "Work profile setup" -> setup()
                else -> AlertDialog.Builder(this).setMessage("Shob clone app ar data muchhe jabe")
                    .setPositiveButton("Muchho") { _, _ -> dpm.wipeData(0) }
                    .setNegativeButton("Na", null).show()
            }
        }.show()
    }

    private fun setup() {
        val provision = DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE
        if (!dpm.isProvisioningAllowed(provision))
            return toast("Setup kora jacche na. Age theke work profile thakte pare")
        startActivityForResult(Intent(provision).putExtra(
            DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME, admin(this)), 1)
    }

    private fun privacy() {
        val a = admin(this)
        val labels = arrayOf("Screenshot bondho", "Copy-paste alada", "Work caller ID bondho")
        val on = booleanArrayOf(dpm.getScreenCaptureDisabled(a), opts.getBoolean("nocopy", false),
            dpm.getCrossProfileCallerIdDisabled(a))
        AlertDialog.Builder(this).setTitle("Privacy").setMultiChoiceItems(labels, on) { _, n, c ->
            when (n) {
                0 -> dpm.setScreenCaptureDisabled(a, c)
                1 -> {
                    val rule = UserManager.DISALLOW_CROSS_PROFILE_COPY_PASTE
                    if (c) dpm.addUserRestriction(a, rule) else dpm.clearUserRestriction(a, rule)
                    opts.edit().putBoolean("nocopy", c).apply()
                }
                else -> dpm.setCrossProfileCallerIdDisabled(a, c)
            }
        }.setPositiveButton("OK", null).show()
    }

    private fun report() {
        val allowed = dpm.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)
        val text = "MUSK Clone 2.0\n${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n" +
            "Profile: ${if (inside) "clone" else "main"}\nSetup allowed: $allowed\n" +
            "Install: ${log.getString("install", "-")}\nCrash: ${log.getString("crash", "-")}"
        AlertDialog.Builder(this).setTitle("Status").setMessage(text)
            .setPositiveButton("Copy") { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("status", text))
            }.show()
    }
}
