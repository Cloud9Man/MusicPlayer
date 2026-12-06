package com.noize.sonora

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

object AppIdentity {
    private val launchers = mapOf(
        "Music" to "LauncherMusic",
        "Sonora" to "LauncherSonora",
        "Vinyl Music" to "LauncherVinyl"
    )

    fun apply(context: Context, identity: String) {
        val selected = launchers[identity] ?: launchers.getValue("Music")
        launchers.values.forEach { alias ->
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context.packageName, "${context.packageName}.$alias"),
                if (alias == selected) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }
}
