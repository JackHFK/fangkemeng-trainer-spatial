package com.example.fangkemeng.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.example.fangkemeng.R
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.ProvideTextStyle
import com.pico.spatial.ui.design.Typography

internal val FangVoxel = FontFamily(
    Font(R.font.fang_voxel_regular, FontWeight.Normal),
    Font(R.font.fang_voxel_bold, FontWeight.Bold),
)

/** 品牌标题的手绘字格独立于正文粗体，选中态不会切换字形和基线。 */
internal val FangDisplay = FontFamily(Font(R.font.fang_voxel_display, FontWeight.Bold))

/** Keep SpatialUI metrics and state colors; use the game face in every typography role. */
@Composable
internal fun FangkemengTheme(content: @Composable () -> Unit) {
    val native = PicoTheme.typography
    val voxels = remember(native) {
        fun TextStyle.voxel() = copy(fontFamily = FangVoxel)
        Typography(native.bodyLarge.voxel(), native.bodyLargeMultiline.voxel(),
            native.bodyMedium.voxel(), native.bodyMediumMultiline.voxel(), native.bodySmall.voxel(), native.bodyTiny.voxel(),
            native.displayLarge.voxel(), native.displayMedium.voxel(), native.displaySmall.voxel(),
            native.headlineLarge.voxel(), native.headlineMedium.voxel(), native.headlineSmall.voxel(),
            native.labelLarge.voxel(), native.labelMedium.voxel(), native.labelSmall.voxel(),
            native.titleLarge.voxel(), native.titleMedium.voxel(), native.titleSmall.voxel())
    }
    // PicoTheme 只设置角色表；无 style 的 Text 再从 LocalTextStyle 获取字体。
    PicoTheme(typography = voxels) {
        ProvideTextStyle(TextStyle(fontFamily = FangVoxel), content = content)
    }
}
