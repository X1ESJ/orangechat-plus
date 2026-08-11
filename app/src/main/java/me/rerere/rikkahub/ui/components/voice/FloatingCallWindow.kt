/*
 * DeepSky
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package me.rerere.rikkahub.ui.components.voice

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import me.rerere.rikkahub.RouteActivity

/**
 * 系统级通话悬浮球（显示在其他应用上层）：
 * 通话进行中由 [me.rerere.rikkahub.service.VoiceCallService] 管理，
 * 白色圆形 + 黑色话筒，可拖动并吸附屏幕左右边缘，点击回到通话页。
 *
 * 需要 SYSTEM_ALERT_WINDOW 权限；未授权时静默跳过（不崩溃），
 * 可在「显示设置 → 语音通话」中申请权限。
 */
object FloatingCallWindow {
    private const val TAG = "FloatingCallWindow"

    private var windowManager: WindowManager? = null
    private var ballView: FrameLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    fun isShowing(): Boolean = ballView != null

    fun show(context: Context, conversationId: String) {
        val appContext = context.applicationContext
        if (ballView != null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(appContext)) {
            Log.w(TAG, "无悬浮窗权限，不显示通话悬浮球")
            return
        }
        try {
            val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val density = appContext.resources.displayMetrics.density
            val size = (52 * density).toInt()
            val margin = (12 * density).toInt()
            val touchSlop = ViewConfiguration.get(appContext).scaledTouchSlop

            val ball = FrameLayout(appContext).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(0xFFFFFFFF.toInt())
                    setStroke((1 * density).toInt(), 0x1F000000)
                }
                elevation = 8 * density

                val icon = ImageView(appContext).apply {
                    setImageResource(android.R.drawable.ic_btn_speak_now)
                    setColorFilter(0xFF000000.toInt())
                }
                addView(
                    icon,
                    FrameLayout.LayoutParams(
                        (24 * density).toInt(),
                        (24 * density).toInt(),
                        Gravity.CENTER,
                    )
                )

                // 点击 → 回到通话页
                setOnClickListener {
                    openVoiceCall(appContext, conversationId)
                }

                // 拖拽 + 松手吸附屏幕左右边缘（点击与拖拽分离）
                setOnTouchListener(object : View.OnTouchListener {
                    private var startX = 0f
                    private var startY = 0f
                    private var initX = 0
                    private var initY = 0
                    private var moved = false

                    override fun onTouch(v: View, e: MotionEvent): Boolean {
                        val p = this@FloatingCallWindow.layoutParams ?: return false
                        when (e.action) {
                            MotionEvent.ACTION_DOWN -> {
                                startX = e.rawX
                                startY = e.rawY
                                initX = p.x
                                initY = p.y
                                moved = false
                            }
                            MotionEvent.ACTION_MOVE -> {
                                val dx = e.rawX - startX
                                val dy = e.rawY - startY
                                if (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop) {
                                    moved = true
                                }
                                if (moved) {
                                    p.x = initX + dx.toInt()
                                    p.y = initY + dy.toInt()
                                    try {
                                        wm.updateViewLayout(v, p)
                                    } catch (_: Exception) {
                                    }
                                }
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                if (moved) {
                                    // 松手吸附到最近的屏幕边缘
                                    val bounds = if (Build.VERSION.SDK_INT >= 30) {
                                        wm.currentWindowMetrics.bounds
                                    } else {
                                        android.graphics.Rect(
                                            0, 0,
                                            wm.defaultDisplay?.width ?: 1080,
                                            wm.defaultDisplay?.height ?: 1920,
                                        )
                                    }
                                    p.x = if (p.x + size / 2 < bounds.width() / 2) {
                                        margin - size
                                    } else {
                                        bounds.width() - margin
                                    }
                                    p.y = p.y.coerceIn(0, bounds.height() - size)
                                    try {
                                        wm.updateViewLayout(v, p)
                                    } catch (_: Exception) {
                                    }
                                    v.performClick()
                                }
                            }
                        }
                        // 已发生拖动则消费事件，未拖动交给点击监听
                        return moved
                    }
                })
            }

            val bounds = if (Build.VERSION.SDK_INT >= 30) {
                wm.currentWindowMetrics.bounds
            } else {
                android.graphics.Rect(
                    0, 0,
                    wm.defaultDisplay?.width ?: 1080,
                    wm.defaultDisplay?.height ?: 1920,
                )
            }
            val lp = WindowManager.LayoutParams(
                size,
                size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = bounds.width() - size - margin
                y = (bounds.height() * 0.55).toInt()
            }
            layoutParams = lp

            wm.addView(ball, lp)
            windowManager = wm
            ballView = ball
            layoutParams = lp
        } catch (e: Exception) {
            Log.e(TAG, "显示通话悬浮球失败", e)
        }
    }

    fun hide() {
        ballView?.let { v ->
            try {
                windowManager?.removeView(v)
            } catch (_: Exception) {
            }
        }
        ballView = null
        windowManager = null
        layoutParams = null
    }

    private fun openVoiceCall(context: Context, conversationId: String) {
        val intent = Intent(context, RouteActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("openVoiceCallConversationId", conversationId)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "打开通话页失败", e)
        }
    }
}
