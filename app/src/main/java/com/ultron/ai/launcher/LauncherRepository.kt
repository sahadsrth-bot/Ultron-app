package com.ultron.ai.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.MediaStore
import android.provider.Telephony
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
    FAMPAY,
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

        // 3. FamPay
        val famPayApp = byPkg["com.fampay.in"]
            ?: installedApps.firstOrNull { it.label.contains("fampay", ignoreCase = true) }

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
            DockAppItem(DockSlotType.FAMPAY, "FamPay", famPayApp?.packageName ?: "com.fampay.in", famPayApp?.icon),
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
            DockSlotType.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            DockSlotType.FAMPAY, DockSlotType.CODM -> return false
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    fun launchPackage(packageName: String): Boolean {
        val launchIntent = pm.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        } ?: return false
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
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
