package com.ptu.campus.pickup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build
import com.ptu.campus.MainActivity
import com.ptu.campus.R

object PickupShortcuts {
    fun pin(context: Context, dest: PickupDestination): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false

        val launch = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(PickupLauncher.EXTRA_DESTINATION, dest.key)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val info = ShortcutInfo.Builder(context, "pickup_" + dest.key)
            .setShortLabel(dest.shortLabel)
            .setLongLabel(dest.title)
            .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(launch)
            .build()

        val callback = Intent(context, PickupReceiver::class.java).apply {
            action = PickupLauncher.ACTION_PIN_RESULT
            putExtra(PickupLauncher.EXTRA_DESTINATION, dest.key)
        }
        val pi = PendingIntent.getBroadcast(
            context, 9000 + dest.ordinal, callback,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return sm.requestPinShortcut(info, pi.intentSender)
    }
}
