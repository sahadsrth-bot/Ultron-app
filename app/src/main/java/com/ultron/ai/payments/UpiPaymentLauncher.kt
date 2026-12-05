package com.ultron.ai.payments

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import com.ultron.ai.core.UpiPaymentRequest
import java.util.Locale

object UpiPaymentLauncher {

    const val FAMPAY_PACKAGE = "com.fampay.in"

    fun buildUpiUri(request: UpiPaymentRequest): Uri {
        val formattedAmount = String.format(Locale.US, "%.2f", request.amountInr)
        return Uri.Builder()
            .scheme("upi")
            .authority("pay")
            .appendQueryParameter("pa", request.upiId.trim())
            .appendQueryParameter("pn", request.contactName.trim())
            .appendQueryParameter("am", formattedAmount)
            .appendQueryParameter("cu", "INR")
            .appendQueryParameter("tn", request.note.trim())
            .build()
    }

    fun isPackageInstalled(context: Context, packageName: String = FAMPAY_PACKAGE): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun launchUpiIntent(
        context: Context,
        request: UpiPaymentRequest,
        preferPopUpWindow: Boolean = false
    ): Boolean {
        val uri = buildUpiUri(request)
        val baseIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (preferPopUpWindow) {
                addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
        }

        val optionsBundle = if (preferPopUpWindow) {
            runCatching {
                val dm = context.resources.displayMetrics
                val width = (dm.widthPixels * 0.86f).toInt()
                val height = (dm.heightPixels * 0.56f).toInt()
                val left = (dm.widthPixels - width) / 2
                val top = (dm.heightPixels - height) / 2
                ActivityOptions.makeBasic()
                    .setLaunchBounds(Rect(left, top, left + width, top + height))
                    .toBundle()
            }.getOrNull()
        } else {
            null
        }

        // First try targeting FamPay directly if installed
        if (isPackageInstalled(context, FAMPAY_PACKAGE)) {
            val famIntent = Intent(baseIntent).apply { setPackage(FAMPAY_PACKAGE) }
            val resolved = famIntent.resolveActivity(context.packageManager) != null
            if (resolved) {
                return runCatching {
                    context.startActivity(famIntent, optionsBundle)
                    true
                }.getOrDefault(false)
            }
        }

        // Fallback to system UPI chooser
        val chooser = Intent.createChooser(baseIntent, "Pay ₹${String.format(Locale.US, "%.2f", request.amountInr)} via UPI").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser, optionsBundle)
            true
        }.getOrDefault(false)
    }
}
