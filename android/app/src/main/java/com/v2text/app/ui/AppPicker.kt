package com.v2text.app.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent

/** Lists launchable apps (needs the <queries> launcher intent in the manifest). */
object AppPicker {
    fun apps(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }.sortedBy { it.second.lowercase() }
    }

    fun label(ctx: Context, pkg: String): String = try {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    fun pick(a: Activity, onPick: (pkg: String, label: String) -> Unit) {
        val list = apps(a)
        AlertDialog.Builder(a).setTitle("Choose an app")
            .setItems(list.map { it.second }.toTypedArray()) { _, i -> onPick(list[i].first, list[i].second) }.show()
    }
}
