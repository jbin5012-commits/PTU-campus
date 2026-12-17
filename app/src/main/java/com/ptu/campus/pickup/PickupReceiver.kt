package com.ptu.campus.pickup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

class PickupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            PickupLauncher.ACTION_OPEN -> {
                val dest = PickupDestination.fromKey(
                    intent.getStringExtra(PickupLauncher.EXTRA_DESTINATION),
                ) ?: return
                PickupLauncher.open(context, dest)
            }
            PickupLauncher.ACTION_PIN_RESULT -> {
                val dest = PickupDestination.fromKey(
                    intent.getStringExtra(PickupLauncher.EXTRA_DESTINATION),
                ) ?: return
                Toast.makeText(context, "已将「${dest.shortLabel}」添加到桌面", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
