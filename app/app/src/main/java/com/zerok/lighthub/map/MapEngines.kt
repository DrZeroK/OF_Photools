package com.zerok.lighthub.map

import android.content.Context
import com.zerok.lighthub.BuildConfig

/** 按 key 是否配置好决定用真实地图还是降级实现。 */
object MapEngines {
    fun create(context: Context, dark: Boolean): MapEngine =
        if (BuildConfig.AMAP_KEY.isBlank()) NoMapEngine() else AMapEngine(context.applicationContext, dark)
}
