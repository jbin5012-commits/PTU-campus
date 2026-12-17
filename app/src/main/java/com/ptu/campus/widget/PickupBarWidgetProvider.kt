package com.ptu.campus.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.ptu.campus.R
import com.ptu.campus.pickup.PickupDestination
import com.ptu.campus.pickup.PickupLauncher
import com.ptu.campus.pickup.PickupReceiver

class PickupBarWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { update(context, appWidgetManager, it) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        update(context, appWidgetManager, appWidgetId)
    }

    companion object {
        private val cells: List<Pair<Int, PickupDestination>> = listOf(
            R.id.pickup_btn_cainiao to PickupDestination.CAINIAO,
            R.id.pickup_btn_taobao to PickupDestination.TAOBAO,
            R.id.pickup_btn_pdd to PickupDestination.PINDUODUO,
            R.id.pickup_btn_taobao_pending to PickupDestination.TAOBAO_PENDING,
            R.id.pickup_btn_pdd_pending to PickupDestination.PINDUODUO_PENDING,
            R.id.pickup_btn_jd to PickupDestination.JD,
            R.id.pickup_btn_xhs to PickupDestination.XHS,
        )

        fun update(context: Context, mgr: AppWidgetManager, id: Int) {
            val rv = RemoteViews(context.packageName, R.layout.widget_pickup_bar)
            cells.forEachIndexed { index, pair ->
                val (viewId, dest) = pair
                rv.setOnClickPendingIntent(viewId, pending(context, index, dest))
            }
            mgr.updateAppWidget(id, rv)
        }

        fun updateAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(context, PickupBarWidgetProvider::class.java))
            ids.forEach { update(context, mgr, it) }
        }

        private fun pending(context: Context, index: Int, dest: PickupDestination): PendingIntent {
            val intent = Intent(context, PickupReceiver::class.java).apply {
                action = PickupLauncher.ACTION_OPEN
                putExtra(PickupLauncher.EXTRA_DESTINATION, dest.key)
                data = Uri.parse("ptu://pickup/" + dest.key)
            }
            return PendingIntent.getBroadcast(
                context, 9100 + index, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
