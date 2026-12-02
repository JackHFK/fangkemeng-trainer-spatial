package com.example.fangkemeng.ui.art

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.example.fangkemeng.ui.PokeColors

private val EnergyGold = Color(0xFFDFB974) // design-style: fixed-figma-color E01 能量豆铜金
private val EnergyDark = Color(0xFF876938) // design-style: fixed-figma-color B01 纸面消耗深铜
private val EnergyEdge = Color(0xFFA1B8A1) // design-style: fixed-figma-color E01 空槽描边

/** 战斗与手册共用同一豆形。完整数值只进入语义，不占纸面。 */
@Composable
internal fun EnergyBeans(
    active: Int, capacity: Int, label: String, beanSize: DpSize, spacing: Dp = 3.dp,
    onPaper: Boolean = false, emphasized: Boolean = false,
) {
    Row(Modifier.semantics {
        contentDescription = label
        stateDescription = if (onPaper) "$capacity 格" else "$active 亮，$capacity 槽"
    }, horizontalArrangement = Arrangement.spacedBy(spacing)) {
        repeat(capacity) { index ->
            Canvas(Modifier.size(beanSize.width, beanSize.height)) {
                val w = size.width
                val h = size.height
                val bean = Path().apply {
                    moveTo(.20f * w, .10f * h); lineTo(.80f * w, .10f * h)
                    lineTo(.96f * w, .35f * h); lineTo(.96f * w, .67f * h)
                    lineTo(.80f * w, .9f * h); lineTo(.20f * w, .9f * h)
                    lineTo(.04f * w, .67f * h); lineTo(.04f * w, .35f * h); close()
                }
                if (index < active) {
                    drawPath(bean, when {
                        onPaper -> EnergyDark
                        emphasized -> PokeColors.Gold
                        else -> EnergyGold
                    })
                    drawLine(if (onPaper) EnergyGold else PokeColors.PaperText,
                        Offset(w * .24f, h * .28f), Offset(w * .76f, h * .28f), h * .12f)
                } else drawPath(bean, when {
                    onPaper -> EnergyDark
                    emphasized -> PokeColors.PaperTextDim
                    else -> EnergyEdge
                }, style = Stroke(h * .10f))
            }
        }
    }
}
