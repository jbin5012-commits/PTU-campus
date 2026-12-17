package com.ptu.campus.pickup

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast

object PickupLauncher {
    private const val TAG = "PickupDeepLink"

    const val ACTION_OPEN = "com.ptu.campus.PICKUP_OPEN"
    const val ACTION_PIN_RESULT = "com.ptu.campus.PICKUP_PIN_RESULT"
    const val EXTRA_DESTINATION = "destination"

    fun open(context: Context, dest: PickupDestination) {
        for (uri in dest.appUris) {
            if (tryOpen(context, uri, dest.packageName)) return
        }
        if (dest.openAppWhenDeepLinkUnavailable && tryOpenInstalledApp(context, dest.packageName)) {
            Toast.makeText(
                context,
                dest.title + "没有公开直达链接，已打开官方 App，请在 App 内查看取件码",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        if (tryOpen(context, dest.webUri, dest.packageName)) return
        if (tryOpen(context, dest.webUri, null)) return
        Toast.makeText(context, "暂时打不开" + dest.title, Toast.LENGTH_SHORT).show()
    }

    private fun tryOpen(context: Context, uri: String, packageName: String?): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            if (!packageName.isNullOrEmpty()) intent.setPackage(packageName)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(context.packageManager) == null) {
                Log.i(TAG, "No activity resolved for $uri with package $packageName")
                return false
            }
            context.startActivity(intent)
            Log.i(TAG, "Opened $uri")
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Could not open $uri with package $packageName", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not open $uri with package $packageName", e)
            false
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Could not open $uri with package $packageName", e)
            false
        }
    }

    private fun tryOpenInstalledApp(context: Context, packageName: String): Boolean {
        return try {
            val launch = context.packageManager.getLaunchIntentForPackage(packageName)
            if (launch == null) {
                Log.i(TAG, "No launch activity found for package $packageName")
                return false
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            Log.i(TAG, "Opened installed app $packageName")
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Could not open installed app $packageName", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not open installed app $packageName", e)
            false
        }
    }
}
