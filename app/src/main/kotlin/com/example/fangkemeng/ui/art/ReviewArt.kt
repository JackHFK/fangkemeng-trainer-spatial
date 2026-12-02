package com.example.fangkemeng.ui.art

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fangkemeng.R
import com.example.fangkemeng.ui.FangVoxel
import com.example.fangkemeng.ui.FangDisplay
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.LocalTextStyle
import com.pico.spatial.ui.design.Text

/** 坐标与 R5 的 1600×900 效果图对应；原生窗口缩放时保持同一构图。 */
internal class ReviewLayout(val unit: Dp) {
    fun d(value: Int) = unit * value.toFloat()
    fun at(x: Int, y: Int) = Modifier.offset(d(x), d(y))
    fun rect(x: Int, y: Int, w: Int, h: Int) = at(x, y).size(d(w), d(h))
    fun type(value: Int) = (unit.value * value).sp
}

internal object ReviewInk {
    val dark = Color(0xFF102D26) // design-style: fixed-figma-color R5 宣纸与墨绿画框色板
    val ink = Color(0xFF163930) // design-style: fixed-figma-color R5 纸面墨字
    val cream = Color(0xFFFFF2CD) // design-style: fixed-figma-color R5 深色皮革上的字标
    val mint = Color(0xFFBFDDBD) // design-style: fixed-figma-color R5 玉色辅文
    val gold = Color(0xFFF7CF7B) // design-style: fixed-figma-color R5 铜金强调色
    val warning = Color(0xFFF2C49C) // design-style: fixed-figma-color R5 失败与金额反馈色
    val muted = Color(0xFF536D58) // design-style: fixed-figma-color R5 书页退后层文字
    val titleFace = Color(0xFFFFF0B8) // design-style: fixed-figma-color 品牌字金面
    val titleEdge = Color(0xFF39845A) // design-style: fixed-figma-color 品牌字向下的绿面
    val titleRim = Color(0xFF162E21) // design-style: fixed-figma-color 品牌字深轮廓
}

internal enum class ReviewTone(@DrawableRes val art: Int, val ink: Color) {
    Dark(R.drawable.review_dark, ReviewInk.cream),
    Jade(R.drawable.review_jade, ReviewInk.cream),
    Gold(R.drawable.review_gold, ReviewInk.ink),
    Danger(R.drawable.review_danger, ReviewInk.cream),
    Paper(R.drawable.review_paper, ReviewInk.ink),
    Live(R.drawable.review_live, ReviewInk.cream),
    Off(R.drawable.review_off, Color(0xFFD1D8C6)), // design-style: fixed-figma-color R5 灰绿禁用徽记
}

@Composable
internal fun ReviewFrame(
    background: @Composable (Modifier) -> Unit = {},
    shade: Color = Color.Transparent,
    content: @Composable ReviewLayout.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // 材质和场景画到窗口边界；控件仍使用等比例的安全版心。
        background(Modifier.matchParentSize())
        if (shade != Color.Transparent) Box(Modifier.matchParentSize().background(shade))
        val unit = minOf(maxWidth / 1600f, maxHeight / 900f)
        Box(Modifier.size(unit * 1600f, unit * 900f)) {
            ReviewLayout(unit).content()
        }
    }
}

@Composable
internal fun ReviewPlate(tone: ReviewTone, modifier: Modifier) {
    GameNineSlice(tone.art, modifier, sourceInset = 19, cornerDp = 11)
}

/** R5 战斗外框的对称留边只容纳落影，保持正文和命中区相对附件中心的位置。 */
@Composable
internal fun BattleReviewPlate(
    @DrawableRes art: Int?,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier) {
        if (art == null) ReviewPlate(ReviewTone.Dark, Modifier.matchParentSize())
        else GameImage(art, Modifier.matchParentSize(), crop = false)
        Box(Modifier.padding(if (art == null) 0.dp else 19.dp), content = content)
    }
}

@Composable
internal fun ReviewButton(
    label: String, onClick: () -> Unit, modifier: Modifier,
    tone: ReviewTone = ReviewTone.Jade, enabled: Boolean = true, font: Int = 17,
) {
    val visible = if (enabled) tone else ReviewTone.Off
    ReviewControl(onClick, modifier, tone, enabled) {
        Text(label, Modifier.padding(horizontal = 4.dp), fontSize = font.sp, fontFamily = FangVoxel, color = visible.ink,
            fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
internal fun ReviewControl(onClick: () -> Unit, modifier: Modifier, tone: ReviewTone,
    enabled: Boolean = true, content: @Composable BoxScope.(Color) -> Unit) {
    val visible = if (enabled) tone else ReviewTone.Off
    Button(onClick, modifier = modifier, enabled = enabled, shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = visible.ink)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            ReviewPlate(visible, Modifier.matchParentSize())
            content(visible.ink)
        }
    }
}

@Composable
internal fun ReviewLayout.Caption(label: String, x: Int, y: Int, size: Int, color: Color = ReviewInk.cream,
    bold: Boolean = false, width: Int? = null) {
    val modifier = at(x, y).then(if (width == null) Modifier else Modifier.width(d(width)))
    Text(label, modifier, color = color, fontSize = type(size), fontFamily = FangVoxel, lineHeight = type(size + 8),
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}

/** 营地共用的顶部居中文字，不为结构区增加背景。 */
@Composable
internal fun ReviewLayout.CenterCaption(label: String, y: Int, size: Int, color: Color = ReviewInk.cream,
    bold: Boolean = false, width: Int = 1000) {
    Text(label, rect((1600 - width) / 2, y, width, size + 14), color = color, fontFamily = FangVoxel,
        fontSize = type(size), lineHeight = type(size + 8), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}

/** 品牌字的轮廓与只朝下的绿面直接来自字形，饰层不产生重复读屏节点。 */
@Composable
internal fun BrandTitle(label: String, modifier: Modifier, size: TextUnit, depth: Dp, rim: Dp,
    align: TextAlign = TextAlign.Center) {
    val normal = LocalTextStyle.current
    val stroke = with(LocalDensity.current) { rim.toPx() }
    Box(modifier) {
        val fill = Modifier.fillMaxWidth()
        @Composable fun layer(color: Color, offset: Dp, outline: Boolean = false, decor: Boolean = true) {
            Text(label, fill.offset(y = offset).then(if (decor) Modifier.clearAndSetSemantics {} else Modifier),
                fontSize = size, color = color, fontFamily = FangDisplay, fontWeight = FontWeight.Bold,
                textAlign = align, maxLines = 1, style = if (outline) normal.copy(drawStyle = Stroke(stroke)) else normal)
        }
        layer(ReviewInk.titleRim, depth, outline = true)
        layer(ReviewInk.titleRim, 0.dp, outline = true)
        layer(ReviewInk.titleEdge, depth)
        layer(ReviewInk.titleEdge, depth * (2f / 3f))
        layer(ReviewInk.titleEdge, depth * (1f / 3f))
        layer(ReviewInk.titleFace, 0.dp, decor = false)
    }
}

@Composable
internal fun ReviewLayout.DisplayTitle(label: String, y: Int = 71, size: Int = 62, x: Int = 350, width: Int = 900,
    align: TextAlign = TextAlign.Center) {
    BrandTitle(label, at(x, y).width(d(width)), type(size), d((size * .17f).toInt()),
        d((size * .09f).toInt()), align)
}

@Composable
internal fun ReviewLayout.Action(label: String, x: Int, y: Int, w: Int, h: Int, onClick: () -> Unit,
    tone: ReviewTone = ReviewTone.Jade, enabled: Boolean = true, size: Int = 25) {
    ReviewButton(label, onClick, rect(x, y, w, h), tone, enabled, type(size).value.toInt().coerceAtLeast(12))
}

/** R5 货架的灰绿提示牌；保留禁用语义，不注册购买动作或再次压暗文字。 */
@Composable
internal fun ReviewLayout.DisabledSign(label: String, x: Int, y: Int, w: Int, h: Int, size: Int) {
    Box(rect(x, y, w, h).semantics(mergeDescendants = true) { role = Role.Button; disabled() },
        contentAlignment = Alignment.Center) {
        ReviewPlate(ReviewTone.Off, Modifier.matchParentSize())
        Text(label, color = ReviewTone.Off.ink, fontSize = type(size), fontFamily = FangVoxel,
            fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
internal fun ReviewLayout.Heading(title: String, tag: String, x: Int = 87, y: Int = 68, size: Int = 57) {
    Caption(tag, x, y, 23, ReviewInk.mint, true)
    Caption(title, x, y + 39, size, bold = true)
    Spacer(rect(x, y + size + 63, 113, 2).background(ReviewInk.gold))
}

@Composable
internal fun ReviewLayout.Wallet(label: String, value: Int, x: Int = 1270, y: Int = 68) {
    ReviewPlate(ReviewTone.Dark, rect(x, y, 248, 52))
    Row(rect(x + 12, y, 220, 52), verticalAlignment = Alignment.CenterVertically) {
        GameImage(R.drawable.review_coin, Modifier.size(d(36)), crop = false)
        Spacer(Modifier.width(d(9)))
        Text("$label $value", fontSize = type(25), color = ReviewInk.gold, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
internal fun ReviewLayout.Veil() {
    Spacer(Modifier.fillMaxSize().background(Color(0xA00A2721))) // design-style: fixed-figma-color R5 弹窗的局部墨绿遮罩
}
