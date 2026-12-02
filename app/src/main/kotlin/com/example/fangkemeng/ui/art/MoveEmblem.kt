package com.example.fangkemeng.ui.art

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.fangkemeng.R
import com.example.fangkemeng.model.Move
import com.example.fangkemeng.model.Relic
import kotlin.math.roundToInt

/** 以招式名取图；同一伙伴的招式不会只用属性色区分。 */
@Composable
internal fun MoveEmblem(move: Move, modifier: Modifier) {
    AdventureEmblem(moveIndex(move), modifier)
}

/** 手册使用 R5 纸面章，不改变战斗指令的招式图或招式映射。 */
@Composable
internal fun HandbookMoveEmblem(move: Move, chosen: Boolean, modifier: Modifier) {
    AdventureEmblem(moveIndex(move), modifier, R.drawable.handbook_move_emblems,
        if (chosen) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }))
}

private fun moveIndex(move: Move): Int = when (move.name) {
        "嫩芽击" -> 0
        "种子连射" -> 1
        "藤鞭", "扫尾" -> 2
        "水泡" -> 3
        "龟壳冲撞" -> 4
        "潮汐" -> 5
        "冲浪" -> 24
        "硬化冲撞", "落石" -> 6
        "种子炸弹", "岩崩" -> 7
        "地震" -> 25
        "电光" -> 8
        "超载", "蓄气" -> 9
        "振翼" -> 10
        "火息" -> 11
        "俯冲", "加农水炮", "撞击" -> 12
        "疾冲", "猛扑" -> 13
        "缩壳", "硬壳" -> 14
        "咬碎", "虫咬" -> 15
        "怒吼", "尖啸", "咆哮", "漩涡" -> 16
        "爪击", "龙爪" -> 17
        "木槌" -> 18
        "啄击" -> 19
        "烈焰" -> 20
        "雷牙" -> 21
        "铁壁" -> 22
        else -> 23
}

/** R5 奖台和货架共用原画形状，展示框决定最终大小。 */
@Composable
internal fun RewardObject(relic: Relic?, needsRescue: Boolean, modifier: Modifier) {
    val resource = when (relic) {
        Relic.LEAF_CREST -> R.drawable.review_reward_object_leaf
        Relic.TIDE_CREST -> R.drawable.review_reward_object_tide
        Relic.EMBER_CREST -> R.drawable.review_reward_object_ember
        Relic.VOLT_CREST -> R.drawable.review_reward_object_volt
        Relic.FIRST_MOVE -> R.drawable.review_reward_object_first
        Relic.ENERGY_TANK -> R.drawable.review_reward_object_energy
        Relic.MED_BAG -> R.drawable.review_reward_object_bag
        Relic.CAT_COLLAR -> R.drawable.review_reward_object_cat
        Relic.ECHO_FANG -> R.drawable.review_reward_object_echo
        Relic.LAST_STAND -> R.drawable.review_reward_object_last
        null -> if (needsRescue) R.drawable.review_reward_object_rescue else R.drawable.review_reward_object_rest
    }
    Image(painterResource(resource), contentDescription = null, modifier = modifier, contentScale = ContentScale.Fit)
}

@Composable
private fun AdventureEmblem(index: Int, modifier: Modifier, @DrawableRes resource: Int = R.drawable.move_emblems,
    tint: ColorFilter? = null) {
    val atlas = ImageBitmap.imageResource(resource)
    val tile = atlas.width / 6
    Canvas(modifier) {
        drawImage(atlas, srcOffset = IntOffset(index % 6 * tile, index / 6 * tile), srcSize = IntSize(tile, tile),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), colorFilter = tint)
    }
}
