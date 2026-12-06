package com.ultron.ai.payments

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.ultron.ai.comms.CommunicationsHelper
import com.ultron.ai.core.UpiPaymentRequest
import java.util.Locale

data class UpiAppOption(
    val id: String,
    val label: String,
    val packageName: String?
)

object UpiPaymentLauncher {

    const val FAMPAY_PACKAGE = "com.fampay.in"

    private val KNOWN_UPI_APPS = listOf(
        UpiAppOption("gpay", "Google Pay", "com.google.android.apps.nbu.paisa.user"),
        UpiAppOption("phonepe", "PhonePe", "com.phonepe.app"),
        UpiAppOption("paytm", "Paytm", "net.one97.paytm"),
        UpiAppOption("bhim", "BHIM", "in.org.npci.upiapp"),
        UpiAppOption("fampay", "FamPay", "com.fampay.in"),
        UpiAppOption("amazonpay", "Amazon Pay", "in.amazon.mShop.android.shopping"),
        UpiAppOption("cred", "CRED", "com.dreamplug.androidapp"),
        UpiAppOption("navi", "Navi", "com.naviapp"),
        UpiAppOption("supermoney", "super.money", "money.super.payments"),
        UpiAppOption("whatsapp", "WhatsApp", "com.whatsapp")
    )

    private val UPI_ALIASES = mapOf(
        "gpay" to "com.google.android.apps.nbu.paisa.user",
        "google pay" to "com.google.android.apps.nbu.paisa.user",
        "googlepay" to "com.google.android.apps.nbu.paisa.user",
        "tez" to "com.google.android.apps.nbu.paisa.user",
        "phonepe" to "com.phonepe.app",
        "phone pe" to "com.phonepe.app",
        "paytm" to "net.one97.paytm",
        "bhim" to "in.org.npci.upiapp",
        "bhim upi" to "in.org.npci.upiapp",
        "fampay" to "com.fampay.in",
        "fam" to "com.fampay.in",
        "famapp" to "com.fampay.in",
        "amazon pay" to "in.amazon.mShop.android.shopping",
        "amazonpay" to "in.amazon.mShop.android.shopping",
        "cred" to "com.dreamplug.androidapp",
        "cred pay" to "com.dreamplug.androidapp",
        "navi" to "com.naviapp",
        "super.money" to "money.super.payments",
        "supermoney" to "money.super.payments",
        "whatsapp" to "com.whatsapp",
        "whatsapp pay" to "com.whatsapp"
    )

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

    fun isPackageInstalled(context: Context, packageName: String): Boolean {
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

    fun queryInstalledUpiApps(context: Context): List<UpiAppOption> {
        val pm = context.packageManager
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay?pa=test@upi&pn=UPI&am=1.00&cu=INR"))
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(probe, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(probe, 0)
        }

        val byPkg = LinkedHashMap<String, UpiAppOption>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || byPkg.containsKey(pkg)) continue
            val known = KNOWN_UPI_APPS.firstOrNull { it.packageName == pkg }
            val label = known?.label ?: runCatching { ri.loadLabel(pm).toString().trim() }.getOrDefault(pkg)
            byPkg[pkg] = UpiAppOption(
                id = known?.id ?: pkg,
                label = label.ifBlank { pkg },
                packageName = pkg
            )
        }

        for (known in KNOWN_UPI_APPS) {
            val pkg = known.packageName ?: continue
            if (!byPkg.containsKey(pkg) && isPackageInstalled(context, pkg)) {
                byPkg[pkg] = known
            }
        }
        return byPkg.values.toList()
    }

    fun getSelectableUpiApps(context: Context): List<UpiAppOption> {
        val installed = queryInstalledUpiApps(context)
        return listOf(UpiAppOption("auto", "Any / Ask", null)) + installed
    }

    fun resolveUpiPackage(context: Context, query: String): Pair<String, String>? {
        val clean = query.trim()
        if (clean.isEmpty() || clean.equals("auto", ignoreCase = true) || clean.equals("any", ignoreCase = true)) {
            return null
        }
        val lower = clean.lowercase()

        val aliasedPkg = UPI_ALIASES[lower]
        if (aliasedPkg != null && isPackageInstalled(context, aliasedPkg)) {
            val label = KNOWN_UPI_APPS.firstOrNull { it.packageName == aliasedPkg }?.label ?: clean
            return aliasedPkg to label
        }

        val installed = queryInstalledUpiApps(context)
        val matched = installed.firstOrNull {
            it.packageName.equals(clean, ignoreCase = true) ||
                it.label.equals(clean, ignoreCase = true)
        } ?: installed.firstOrNull {
            it.label.contains(clean, ignoreCase = true) ||
                it.packageName.orEmpty().contains(lower, ignoreCase = true)
        }
        if (matched?.packageName != null) {
            return matched.packageName to matched.label
        }

        if (clean.contains('.') && isPackageInstalled(context, clean)) {
            return clean to clean
        }
        return null
    }

    fun resolveDisplayLabel(context: Context, packageOrQuery: String): String {
        val clean = packageOrQuery.trim()
        if (clean.isEmpty() || clean.equals("auto", ignoreCase = true)) return "Any UPI App"
        return resolveUpiPackage(context, clean)?.second ?: clean
    }

    fun launchUpiIntent(
        context: Context,
        request: UpiPaymentRequest,
        preferPopUpWindow: Boolean = true,
        preferredApp: String = ""
    ): Boolean {
        val uri = buildUpiUri(request)
        val baseIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        fun fireIntent(intent: Intent): Boolean = if (preferPopUpWindow) {
            CommunicationsHelper.launchIntentInSmallWindow(context, intent)
        } else {
            runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }

        val requestedTarget = request.targetApp.trim().ifBlank { preferredApp.trim() }
        val resolvedTarget = resolveUpiPackage(context, requestedTarget)
        if (resolvedTarget != null) {
            val targeted = Intent(baseIntent).apply { setPackage(resolvedTarget.first) }
            if (targeted.resolveActivity(context.packageManager) != null && fireIntent(targeted)) {
                return true
            }
        }

        // If only a single UPI handler is installed, launch it directly; otherwise open chooser for all UPI apps.
        val installed = queryInstalledUpiApps(context)
        if (installed.size == 1 && installed.first().packageName != null) {
            val single = Intent(baseIntent).apply { setPackage(installed.first().packageName) }
            if (single.resolveActivity(context.packageManager) != null && fireIntent(single)) {
                return true
            }
        }

        val chooser = Intent.createChooser(
            baseIntent,
            "Pay ₹${String.format(Locale.US, "%.2f", request.amountInr)} via UPI"
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return fireIntent(chooser)
    }
}
