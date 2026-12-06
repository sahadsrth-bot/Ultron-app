package com.ultron.ai.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Telephony
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.ultron.ai.comms.CommunicationsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledAppInfo(
    val label: String,
    val packageName: String,
    val activityName: String,
    val icon: ImageBitmap?
)

enum class DockSlotType {
    PHONE,
    MESSAGES,
    UPI,
    CODM,
    CAMERA
}

data class DockAppItem(
    val slot: DockSlotType,
    val title: String,
    val packageName: String?,
    val icon: ImageBitmap?
)

class LauncherRepository(private val context: Context) {

    private val pm: PackageManager = context.packageManager

    suspend fun loadInstalledApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        val seen = HashSet<String>()
        resolveInfos
            .asSequence()
            .filter { it.activityInfo.packageName != context.packageName }
            .filter { seen.add("${it.activityInfo.packageName}/${it.activityInfo.name}") }
            .map { ri ->
                val label = runCatching { ri.loadLabel(pm).toString() }
                    .getOrDefault(ri.activityInfo.packageName)
                val drawable = runCatching { ri.loadIcon(pm) }.getOrNull()
                InstalledAppInfo(
                    label = label,
                    packageName = ri.activityInfo.packageName,
                    activityName = ri.activityInfo.name,
                    icon = drawable?.toScaledImageBitmap(96)
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    fun buildDockItems(installedApps: List<InstalledAppInfo>): List<DockAppItem> {
        val byPkg = installedApps.associateBy { it.packageName }

        // 1. Phone
        val dialResolve = pm.resolveActivity(Intent(Intent.ACTION_DIAL), PackageManager.MATCH_DEFAULT_ONLY)
        val phoneApp = dialResolve?.activityInfo?.packageName?.let { byPkg[it] }
            ?: installedApps.firstOrNull {
                it.packageName.contains("dialer", ignoreCase = true) ||
                    it.label.equals("Phone", ignoreCase = true)
            }

        // 2. Messages
        val defaultSmsPkg = runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()
        val messagesApp = defaultSmsPkg?.let { byPkg[it] }
            ?: installedApps.firstOrNull {
                it.packageName.contains("messaging", ignoreCase = true) ||
                    it.label.equals("Messages", ignoreCase = true)
            }

        // 3. UPI App (FamPay / GPay / PhonePe / Paytm / BHIM / any installed UPI app)
        val upiApp = byPkg["com.google.android.apps.nbu.paisa.user"]
            ?: byPkg["com.phonepe.app"]
            ?: byPkg["net.one97.paytm"]
            ?: byPkg["com.fampay.in"]
            ?: byPkg["in.org.npci.upiapp"]
            ?: installedApps.firstOrNull {
                it.label.contains("fampay", ignoreCase = true) ||
                    it.label.contains("famapp", ignoreCase = true) ||
                    it.label.contains("google pay", ignoreCase = true) ||
                    it.label.contains("gpay", ignoreCase = true) ||
                    it.label.contains("phonepe", ignoreCase = true) ||
                    it.label.contains("paytm", ignoreCase = true) ||
                    it.label.contains("bhim", ignoreCase = true)
            }

        // 4. CODM
        val codmApp = byPkg["com.activision.callofduty.shooter"]
            ?: byPkg["com.garena.game.codm"]
            ?: byPkg["com.tencent.tmgp.cod"]
            ?: installedApps.firstOrNull {
                it.label.contains("call of duty", ignoreCase = true) ||
                    it.packageName.contains("callofduty", ignoreCase = true)
            }

        // 5. Camera
        val camResolve = pm.resolveActivity(
            Intent(MediaStore.ACTION_IMAGE_CAPTURE),
            PackageManager.MATCH_DEFAULT_ONLY
        )
        val cameraApp = camResolve?.activityInfo?.packageName?.let { byPkg[it] }
            ?: installedApps.firstOrNull {
                it.packageName.contains("camera", ignoreCase = true) ||
                    it.label.equals("Camera", ignoreCase = true)
            }

        return listOf(
            DockAppItem(DockSlotType.PHONE, "Phone", phoneApp?.packageName, phoneApp?.icon),
            DockAppItem(DockSlotType.MESSAGES, "Messages", messagesApp?.packageName, messagesApp?.icon),
            DockAppItem(DockSlotType.UPI, upiApp?.label?.take(8) ?: "UPI Pay", upiApp?.packageName, upiApp?.icon),
            DockAppItem(DockSlotType.CODM, "CODM", codmApp?.packageName ?: "com.activision.callofduty.shooter", codmApp?.icon),
            DockAppItem(DockSlotType.CAMERA, "Camera", cameraApp?.packageName, cameraApp?.icon)
        )
    }

    fun launchApp(app: InstalledAppInfo): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(app.packageName, app.activityName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            launchPackage(app.packageName)
        }
    }

    fun launchDockItem(item: DockAppItem): Boolean {
        item.packageName?.let { pkg ->
            if (launchPackage(pkg)) return true
        }
        val fallback = when (item.slot) {
            DockSlotType.PHONE -> Intent(Intent.ACTION_DIAL)
            DockSlotType.MESSAGES -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
            DockSlotType.UPI -> Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
            DockSlotType.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            DockSlotType.CODM -> return false
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    fun launchPackage(packageName: String, smallWindow: Boolean = false): Boolean {
        val launchIntent = pm.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        } ?: return false
        return if (smallWindow) {
            CommunicationsHelper.launchIntentInSmallWindow(context, launchIntent)
        } else {
            runCatching {
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
        }
    }

    suspend fun launchAppByQuery(query: String, smallWindow: Boolean = false): Pair<Boolean, String> {
        val clean = query.trim()
        if (clean.isEmpty()) return false to "Empty app name."
        val lower = clean.lowercase()

        val aliasPackage = APP_ALIASES[lower]
        if (aliasPackage != null && launchPackage(aliasPackage, smallWindow)) {
            return true to aliasPackage
        }

        val apps = loadInstalledApps()
        val match = apps.firstOrNull { it.label.equals(clean, ignoreCase = true) }
            ?: apps.firstOrNull { it.packageName.equals(clean, ignoreCase = true) }
            ?: apps.firstOrNull { it.label.startsWith(clean, ignoreCase = true) }
            ?: apps.firstOrNull { it.label.contains(clean, ignoreCase = true) }
            ?: apps.firstOrNull { it.packageName.contains(lower, ignoreCase = true) }

        if (match != null) {
            if (smallWindow && launchPackage(match.packageName, smallWindow = true)) {
                return true to "${match.label} (${match.packageName})"
            }
            if (!smallWindow && launchApp(match)) {
                return true to "${match.label} (${match.packageName})"
            }
        }
        if (clean.contains('.') && launchPackage(clean, smallWindow)) {
            return true to clean
        }
        return false to "App '$clean' not found on device."
    }

    fun searchPlayStore(appName: String, smallWindow: Boolean = false): Pair<Boolean, String> {
        val clean = appName.trim()
        if (clean.isEmpty()) return false to "App name is empty."

        val encoded = Uri.encode(clean)
        val marketIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://search?q=$encoded&c=apps")
        ).apply {
            setPackage("com.android.vending")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val anyMarketIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://search?q=$encoded&c=apps")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val webIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/search?q=$encoded&c=apps")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        fun fire(intent: Intent): Boolean = if (smallWindow) {
            CommunicationsHelper.launchIntentInSmallWindow(context, intent)
        } else {
            runCatching { context.startActivity(intent); true }.getOrDefault(false)
        }

        return when {
            fire(marketIntent) -> true to "Play Store search opened for '$clean'"
            fire(anyMarketIntent) -> true to "App store search opened for '$clean'"
            fire(webIntent) -> true to "Play Store web search opened for '$clean'"
            else -> false to "Unable to open Play Store search for '$clean'."
        }
    }

    companion object {
        private val APP_ALIASES = mapOf(
            "instagram" to "com.instagram.android",
            "insta" to "com.instagram.android",
            "whatsapp" to "com.whatsapp",
            "youtube" to "com.google.android.youtube",
            "yt" to "com.google.android.youtube",
            "facebook" to "com.facebook.katana",
            "fb" to "com.facebook.katana",
            "twitter" to "com.twitter.android",
            "x" to "com.twitter.android",
            "snapchat" to "com.snapchat.android",
            "snap" to "com.snapchat.android",
            "telegram" to "org.telegram.messenger",
            "tg" to "org.telegram.messenger",
            "messenger" to "com.facebook.orca",
            "discord" to "com.discord",
            "signal" to "org.thoughtcrime.securesms",
            "messages" to "com.google.android.apps.messaging",
            "sms" to "com.google.android.apps.messaging",
            "spotify" to "com.spotify.music",
            "chrome" to "com.android.chrome",
            "maps" to "com.google.android.apps.maps",
            "google maps" to "com.google.android.apps.maps",
            "fampay" to "com.fampay.in",
            "famapp" to "com.fampay.in",
            "famx" to "com.fampay.in",
            "fam" to "com.fampay.in",
            "gpay" to "com.google.android.apps.nbu.paisa.user",
            "google pay" to "com.google.android.apps.nbu.paisa.user",
            "phonepe" to "com.phonepe.app",
            "phone pe" to "com.phonepe.app",
            "paytm" to "net.one97.paytm",
            "bhim" to "in.org.npci.upiapp",
            "cred" to "com.dreamplug.androidapp",
            "amazon pay" to "in.amazon.mShop.android.shopping",
            "navi" to "com.naviapp",
            "supermoney" to "money.super.payments",
            "super.money" to "money.super.payments",
            "play store" to "com.android.vending",
            "google play" to "com.android.vending",
            "playstore" to "com.android.vending",
            "settings" to "com.android.settings",
            "codm" to "com.activision.callofduty.shooter",
            "call of duty" to "com.activision.callofduty.shooter"
        )
    }

    fun isDefaultHomeLauncher(): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return resolveInfo?.activityInfo?.packageName == context.packageName
    }

    private fun Drawable.toScaledImageBitmap(sizePx: Int): ImageBitmap? = runCatching {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        setBounds(0, 0, canvas.width, canvas.height)
        draw(canvas)
        bitmap.asImageBitmap()
    }.getOrNull()
}
