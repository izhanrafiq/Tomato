/*
 * Copyright (c) 2026 Nishant Mishra
 *
 * This file is part of Tomato - a minimalist pomodoro timer for Android.
 *
 * Tomato is free software: you can redistribute it and/or modify it under the terms of the GNU
 * General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * Tomato is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even
 * the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General
 * Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with Tomato.
 * If not, see <https://www.gnu.org/licenses/>.
 */

package org.nsh07.pomodoro.focusGuard

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.Settings
import android.telecom.TelecomManager

/**
 * Safety allowlist guaranteeing Focus Guard never blocks Tomato itself, the active launcher,
 * SystemUI, phone/dialer, emergency call screens, Android Settings, default keyboard, clock,
 * or permission/package UI. Cached briefly to avoid repeated `PackageManager` IPC on every event.
 */
class FocusGuardSafetyAllowlist(private val context: Context) {

    @Volatile
    private var cachedPackages: Set<String> = emptySet()

    @Volatile
    private var cacheExpiresAtElapsedMs: Long = 0L

    fun getProtectedPackages(): Set<String> {
        val now = SystemClock.elapsedRealtime()
        val cached = cachedPackages
        if (cached.isNotEmpty() && now < cacheExpiresAtElapsedMs) {
            return cached
        }
        val fresh = computeProtectedPackages()
        cachedPackages = fresh
        cacheExpiresAtElapsedMs = now + CACHE_TTL_MS
        return fresh
    }

    fun isProtected(packageName: String): Boolean {
        if (packageName.isBlank()) return true
        return packageName in getProtectedPackages()
    }

    private fun computeProtectedPackages(): Set<String> {
        val protected = mutableSetOf(
            context.packageName,
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.server.telecom",
            "com.android.phone",
            "com.android.incallui",
            "com.android.emergency",
            "com.android.cellbroadcastreceiver",
            "com.google.android.cellbroadcastreceiver",
            "com.google.android.apps.safetyhub",
            "com.google.android.dialer",
            "com.android.dialer",
            "com.android.deskclock",
            "com.google.android.deskclock",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.vpndialogs",
            // Samsung (One UI)
            "com.samsung.android.incallui",
            "com.samsung.android.dialer",
            "com.samsung.android.app.telephonyui",
            "com.samsung.android.app.clockpackage",
            "com.samsung.android.emergency",
            // OnePlus / Oppo / Realme (OxygenOS / ColorOS)
            "com.oneplus.deskclock",
            "com.coloros.alarmclock",
            "com.oplus.dialer",
            "com.coloros.incallui",
            "com.oplus.incallui",
            // Xiaomi / Redmi / POCO (MIUI / HyperOS)
            "com.miui.clock",
            // Vivo / iQOO (FuntouchOS / OriginOS)
            "com.vivo.deskclock",
            "com.vivo.BBKClock",
            "com.android.BBKClock",
            // Asus / Sony / Huawei / Honor
            "com.asus.deskclock",
            "com.sonymobile.deskclock",
            "com.sonyericsson.organizer",
            "com.huawei.deskclock",
            "com.hihonor.deskclock"
        )

        resolveDefaultLauncherPackage()?.let(protected::add)
        resolveSettingsPackage()?.let(protected::add)
        resolveDefaultDialerPackage()?.let(protected::add)
        resolveIntentPackage(Intent(Intent.ACTION_DIAL))?.let(protected::add)
        resolveIntentPackage(Intent(AlarmClock.ACTION_SHOW_ALARMS))?.let(protected::add)
        resolveDefaultInputMethodPackage()?.let(protected::add)

        return protected
    }

    private fun resolveDefaultLauncherPackage(): String? =
        resolveIntentPackage(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))

    private fun resolveSettingsPackage(): String? =
        resolveIntentPackage(Intent(Settings.ACTION_SETTINGS))

    private fun resolveIntentPackage(intent: Intent): String? = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        info?.activityInfo?.packageName
    }.getOrNull()

    private fun resolveDefaultDialerPackage(): String? = runCatching {
        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        telecom?.defaultDialerPackage
    }.getOrNull()

    private fun resolveDefaultInputMethodPackage(): String? = runCatching {
        val ime = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        ) ?: return@runCatching null
        ime.substringBefore('/').takeIf { it.isNotBlank() }
    }.getOrNull()

    private companion object {
        const val CACHE_TTL_MS = 60_000L
    }
}
