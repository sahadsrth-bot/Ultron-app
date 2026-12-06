package com.ultron.ai.navigation

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.ultron.ai.comms.CommunicationsHelper

object MapsLauncher {

    private const val MAPS_PACKAGE = "com.google.android.apps.maps"

    fun openMaps(
        context: Context,
        query: String,
        navigation: Boolean,
        smallWindow: Boolean = true
    ): Boolean {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return false

        val encoded = Uri.encode(cleanQuery)
        val uri = if (navigation) {
            Uri.parse("google.navigation:q=$encoded")
        } else {
            Uri.parse("geo:0,0?q=$encoded")
        }

        val mapsIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(MAPS_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (mapsIntent.resolveActivity(context.packageManager) != null) {
            val started = if (smallWindow) {
                CommunicationsHelper.launchIntentInSmallWindow(context, mapsIntent)
            } else {
                runCatching {
                    context.startActivity(mapsIntent)
                    true
                }.getOrDefault(false)
            }
            if (started) return true
        }

        val genericIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (genericIntent.resolveActivity(context.packageManager) != null) {
            val started = if (smallWindow) {
                CommunicationsHelper.launchIntentInSmallWindow(context, genericIntent)
            } else {
                runCatching {
                    context.startActivity(genericIntent)
                    true
                }.getOrDefault(false)
            }
            if (started) return true
        }

        val webFallback = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (smallWindow) {
            CommunicationsHelper.launchIntentInSmallWindow(context, webFallback)
        } else {
            runCatching {
                context.startActivity(webFallback)
                true
            }.getOrDefault(false)
        }
    }
}
