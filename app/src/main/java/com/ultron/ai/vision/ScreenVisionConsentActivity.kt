package com.ultron.ai.vision

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.ultron.ai.service.UltronOverlayService

class ScreenVisionConsentActivity : ComponentActivity() {

    private var autoAnalyzeAfterGrant = false

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            UltronOverlayService.startWithProjection(
                context = this,
                resultCode = result.resultCode,
                projectionData = data,
                autoAnalyze = autoAnalyzeAfterGrant
            )
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        autoAnalyzeAfterGrant = intent.getBooleanExtra(EXTRA_AUTO_ANALYZE, false)
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    companion object {
        private const val EXTRA_AUTO_ANALYZE = "extra_auto_analyze"

        fun launch(context: Context, autoAnalyze: Boolean = true) {
            val intent = Intent(context, ScreenVisionConsentActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_AUTO_ANALYZE, autoAnalyze)
            }
            context.startActivity(intent)
        }
    }
}
