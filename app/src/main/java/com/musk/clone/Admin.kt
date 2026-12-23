package com.musk.clone

import android.app.admin.*
import android.content.*

fun admin(c: Context) = ComponentName(c, Admin::class.java)

fun prepare(c: Context) {
    val dpm = c.getSystemService(DevicePolicyManager::class.java)
    if (!dpm.isProfileOwnerApp(c.packageName)) return
    dpm.setProfileName(admin(c), "MUSK Clone")
    dpm.setProfileEnabled(admin(c))
    dpm.clearUserRestriction(admin(c), android.os.UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
    val filter = IntentFilter("com.musk.clone.INSTALL").apply { addCategory(Intent.CATEGORY_DEFAULT) }
    dpm.clearCrossProfileIntentFilters(admin(c))
    dpm.addCrossProfileIntentFilter(admin(c), filter, DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED)
}

class Admin : DeviceAdminReceiver() {
    override fun onProfileProvisioningComplete(context: Context, intent: Intent) = prepare(context)
}
