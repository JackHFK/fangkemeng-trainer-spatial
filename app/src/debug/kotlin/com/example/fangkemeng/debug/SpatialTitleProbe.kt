package com.example.fangkemeng.debug

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.fangkemeng.app.LanternSceneView

/** 模拟器固定时刻取景与正式首页共用原生场景。 */
@Composable
internal fun SpatialTitleProbe(seconds: Float?) {
    LanternSceneView(Modifier.fillMaxSize(), seconds = seconds)
}
