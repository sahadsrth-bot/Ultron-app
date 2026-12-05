package com.ultron.ai.service

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.ultron.ai.R
import com.ultron.ai.core.CoreActivityState
import com.ultron.ai.core.UltronRuntimeState
import kotlin.math.min

class UltronWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = UltronCoreEngine()

    private inner class UltronCoreEngine : Engine() {

        private data class TouchRipple(
            val x: Float,
            val y: Float,
            val createdAtMs: Long
        )

        private val handler = Handler(Looper.getMainLooper())
        private val ripples = mutableListOf<TouchRipple>()

        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        private var lottieDrawable: LottieDrawable? = null
        private var durationSeconds = 3.0f
        private var currentProgress = 0f
        private var currentSpeed = 1.0f
        private var lastFrameMs = 0L
        private var visible = false
        private var surfaceWidth = 0
        private var surfaceHeight = 0

        private val frameRunnable = object : Runnable {
            override fun run() {
                if (!visible) return
                drawFrame()
                handler.postDelayed(this, FRAME_DELAY_MS)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            val result = LottieCompositionFactory.fromRawResSync(applicationContext, R.raw.ai_core)
            val composition = result.value
            if (composition != null) {
                durationSeconds = (composition.duration / 1000f).coerceAtLeast(0.5f)
                lottieDrawable = LottieDrawable().apply {
                    this.composition = composition
                    repeatCount = LottieDrawable.INFINITE
                }
            }
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width
            surfaceHeight = height
            updateDrawableBounds()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                lastFrameMs = SystemClock.uptimeMillis()
                handler.removeCallbacks(frameRunnable)
                handler.post(frameRunnable)
            } else {
                handler.removeCallbacks(frameRunnable)
            }
        }

        override fun onTouchEvent(event: MotionEvent) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN ||
                event.actionMasked == MotionEvent.ACTION_POINTER_DOWN
            ) {
                val idx = event.actionIndex
                synchronized(ripples) {
                    ripples.add(
                        TouchRipple(
                            x = event.getX(idx),
                            y = event.getY(idx),
                            createdAtMs = SystemClock.uptimeMillis()
                        )
                    )
                    if (ripples.size > 16) {
                        ripples.removeAt(0)
                    }
                }
            }
            super.onTouchEvent(event)
        }

        override fun onDestroy() {
            visible = false
            handler.removeCallbacks(frameRunnable)
            lottieDrawable = null
            super.onDestroy()
        }

        private fun updateDrawableBounds() {
            val drawable = lottieDrawable ?: return
            if (surfaceWidth <= 0 || surfaceHeight <= 0) return
            val coreSize = (min(surfaceWidth, surfaceHeight) * 0.72f).toInt()
            val left = (surfaceWidth - coreSize) / 2
            val top = (surfaceHeight - coreSize) / 2
            drawable.setBounds(left, top, left + coreSize, top + coreSize)
        }

        private fun drawFrame() {
            val holder = surfaceHolder
            val canvas: Canvas = try {
                holder.lockCanvas() ?: return
            } catch (_: Exception) {
                return
            }

            try {
                val now = SystemClock.uptimeMillis()
                val dt = ((now - lastFrameMs).coerceIn(1L, 64L)) / 1000f
                lastFrameMs = now

                val state = UltronRuntimeState.coreState.value
                val targetSpeed = when (state) {
                    CoreActivityState.LISTENING,
                    CoreActivityState.THINKING,
                    CoreActivityState.SPEAKING -> 2.2f
                    CoreActivityState.IDLE -> 1.0f
                }
                currentSpeed += (targetSpeed - currentSpeed) * 0.1f
                currentProgress = (currentProgress + (dt * currentSpeed) / durationSeconds) % 1.0f

                // Pure AMOLED pitch-black backdrop
                canvas.drawColor(Color.BLACK)

                // Ambient fiery core halo
                val cx = canvas.width / 2f
                val cy = canvas.height / 2f
                val haloRadius = min(canvas.width, canvas.height) * 0.34f
                glowPaint.color = if (currentSpeed > 1.5f) {
                    Color.argb(38, 255, 179, 0)
                } else {
                    Color.argb(22, 255, 109, 0)
                }
                canvas.drawCircle(cx, cy, haloRadius, glowPaint)

                // Render Lottie AI Core
                lottieDrawable?.let { drawable ->
                    if (drawable.bounds.isEmpty) {
                        updateDrawableBounds()
                    }
                    drawable.progress = currentProgress
                    drawable.draw(canvas)
                }

                // Render golden touch ripples
                drawRipples(canvas, now)
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }

        private fun drawRipples(canvas: Canvas, nowMs: Long) {
            val maxRadius = min(canvas.width, canvas.height) * 0.32f
            synchronized(ripples) {
                val iter = ripples.iterator()
                while (iter.hasNext()) {
                    val ripple = iter.next()
                    val age = nowMs - ripple.createdAtMs
                    if (age >= RIPPLE_DURATION_MS) {
                        iter.remove()
                        continue
                    }
                    val fraction = age.toFloat() / RIPPLE_DURATION_MS.toFloat()
                    val radius = 24f + maxRadius * fraction
                    val alpha = ((1f - fraction) * 235f).toInt().coerceIn(0, 255)

                    ripplePaint.strokeWidth = 6f * (1f - fraction * 0.65f)
                    ripplePaint.color = Color.argb(alpha, 255, 179, 0)
                    canvas.drawCircle(ripple.x, ripple.y, radius, ripplePaint)

                    if (fraction > 0.15f) {
                        val innerFrac = (fraction - 0.15f) / 0.85f
                        val innerAlpha = ((1f - innerFrac) * 180f).toInt().coerceIn(0, 255)
                        ripplePaint.strokeWidth = 3f * (1f - innerFrac * 0.5f)
                        ripplePaint.color = Color.argb(innerAlpha, 255, 109, 0)
                        canvas.drawCircle(ripple.x, ripple.y, radius * 0.68f, ripplePaint)
                    }
                }
            }
        }
    }

    companion object {
        private const val FRAME_DELAY_MS = 16L
        private const val RIPPLE_DURATION_MS = 750L
    }
}
