package com.example.fangkemeng.ui.art

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.fangkemeng.R
import com.example.fangkemeng.model.CreatureId
import com.example.fangkemeng.ui.PokeColors
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
internal fun GameLock(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val diameter = size.minDimension
        drawArc(color, 180f, 180f, false, topLeft = Offset(.25f * diameter, .1f * diameter),
            size = Size(.5f * diameter, .6f * diameter), style = Stroke(.13f * diameter))
        drawRoundRect(color, topLeft = Offset(.15f * diameter, .43f * diameter),
            size = Size(.7f * diameter, .5f * diameter), cornerRadius = CornerRadius(.10f * diameter))
    }
}

/** 画面底板只承担美术，所有文字和交互由同一布局中的原生组件负责。 */
@Composable
internal fun GameImage(@DrawableRes resource: Int, modifier: Modifier = Modifier, crop: Boolean = true) {
    Image(painterResource(resource), contentDescription = null, modifier = modifier,
        contentScale = if (crop) ContentScale.Crop else ContentScale.FillBounds)
}

/** 九宫格保留像素转角，只有边与中心伸缩。 */
@Composable
internal fun GameNineSlice(
    @DrawableRes resource: Int,
    modifier: Modifier = Modifier,
    sourceInset: Int = 40,
    cornerDp: Int = 16,
) {
    val image = ImageBitmap.imageResource(resource)
    Canvas(modifier) {
        val sourceX = intArrayOf(0, sourceInset, image.width - sourceInset, image.width)
        val sourceY = intArrayOf(0, sourceInset, image.height - sourceInset, image.height)
        val corner = min(cornerDp.dp.toPx(), min(size.width, size.height) / 2f).roundToInt()
        val destX = intArrayOf(0, corner, size.width.roundToInt() - corner, size.width.roundToInt())
        val destY = intArrayOf(0, corner, size.height.roundToInt() - corner, size.height.roundToInt())
        for (row in 0..2) for (col in 0..2) {
            val width = destX[col + 1] - destX[col]
            val height = destY[row + 1] - destY[row]
            if (width > 0 && height > 0) drawImage(image,
                srcOffset = IntOffset(sourceX[col], sourceY[row]),
                srcSize = IntSize(sourceX[col + 1] - sourceX[col], sourceY[row + 1] - sourceY[row]),
                dstOffset = IntOffset(destX[col], destY[row]), dstSize = IntSize(width, height))
        }
    }
}

internal enum class GameSurface { PAPER, GREEN, WOOD }

/** 内容面与装饰分层，内边距不参与装饰尺寸计算。 */
@Composable
internal fun GamePanel(
    modifier: Modifier = Modifier,
    surface: GameSurface = GameSurface.PAPER,
    padding: PaddingValues = PaddingValues(18.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier) {
        when (surface) {
            GameSurface.PAPER -> GameNineSlice(R.drawable.light_panel, Modifier.matchParentSize(), 16, 9)
            GameSurface.WOOD -> GameNineSlice(R.drawable.light_button, Modifier.matchParentSize(), 16, 9)
            GameSurface.GREEN -> GameNineSlice(R.drawable.light_selected, Modifier.matchParentSize(), 16, 9)
        }
        Box(Modifier.fillMaxWidth().padding(padding), content = content)
    }
}

/** 像素底板和原生按钮共用一个命中目标；内置组件处理悬停及禁用反馈。 */
@Composable
internal fun GameButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    content: @Composable () -> Unit,
) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier,
        shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent,
            contentColor = PokeColors.Ink)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            GameNineSlice(if (selected) R.drawable.light_selected else R.drawable.light_button,
                Modifier.matchParentSize(), sourceInset = 16, cornerDp = 9)
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                content()
            }
        }
    }
}

/** 内容卡只保留窄铜框，给招式、道具与奖励文字留出完整安全区。 */
@Composable
internal fun GameAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Button(onClick, modifier, enabled = enabled, shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = PokeColors.Ink)) {
        GamePanel(Modifier.fillMaxSize(), padding = PaddingValues(12.dp)) { content() }
    }
}

@Composable
internal fun CreaturePortrait(id: CreatureId, modifier: Modifier = Modifier) {
    val resource = when (id) {
        CreatureId.SEED_CUB -> R.drawable.light_portrait_seed_cub
        CreatureId.VINE_CUB -> R.drawable.light_portrait_vine_cub
        CreatureId.WATER_TURTLE -> R.drawable.light_portrait_water_turtle
        CreatureId.TIDE_TURTLE -> R.drawable.light_portrait_tide_turtle
        CreatureId.BIRD -> R.drawable.light_portrait_bird
        CreatureId.FISH -> R.drawable.light_portrait_fish
        CreatureId.LION -> R.drawable.light_portrait_lion
        CreatureId.DRAGON -> R.drawable.light_portrait_dragon
        CreatureId.CAT -> R.drawable.light_portrait_cat
        CreatureId.GOLEM -> R.drawable.light_portrait_golem
        CreatureId.SPARK_BUG -> R.drawable.light_portrait_spark_bug
        CreatureId.PUFF -> R.drawable.light_portrait_puff
    }
    GameImage(resource, modifier.clip(RoundedCornerShape(8.dp)))
}
