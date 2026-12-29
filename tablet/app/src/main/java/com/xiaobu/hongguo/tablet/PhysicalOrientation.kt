package com.xiaobu.hongguo.tablet

import android.content.Context
import android.content.res.Configuration
import android.view.OrientationEventListener

/**
 * 读取设备当前物理方向（陀螺仪/方向传感器），不受 Activity 强制横竖屏影响。
 * 平板自然方向为竖屏，角度 45~135 / 225~315 视为横屏。
 */
class PhysicalOrientationTracker(context: Context) : OrientationEventListener(context.applicationContext) {
    @Volatile
    private var sensorKnown = false

    @Volatile
    private var lastLandscape: Boolean =
        context.applicationContext.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val isLandscape: Boolean
        get() = lastLandscape

    override fun onOrientationChanged(orientation: Int) {
        if (orientation == ORIENTATION_UNKNOWN) return
        sensorKnown = true
        lastLandscape = orientation in 45..135 || orientation in 225..315
    }

    /** 传感器尚未上报（例如平放）时，用页面真实的系统方向作为回退。 */
    fun updateFallback(landscape: Boolean) {
        if (!sensorKnown) lastLandscape = landscape
    }
}
