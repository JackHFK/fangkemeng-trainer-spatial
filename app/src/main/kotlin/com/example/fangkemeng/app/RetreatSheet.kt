package com.example.fangkemeng.app

import androidx.compose.runtime.Composable
import com.example.fangkemeng.model.RetreatOffer
import com.example.fangkemeng.ui.art.*

/** D01–D03。真实金额只从同一张报价读取，错误和重试保持在原画面。 */
@Composable
internal fun RetreatSheet(offer: RetreatOffer?, error: String?, onCancel: () -> Unit, onConfirm: (RetreatOffer) -> Unit) {
    ReviewPopup(offer, onClose = onCancel) { displayed ->
        ReviewPlate(ReviewTone.Dark, rect(305, 300, 990, 318))
        CloseAt(1220, 311, "关闭放弃确认", onCancel)
        DisplayTitle("放弃挑战？", 324, 46)
        CenterCaption(error ?: "未领的奖励和本局物资不会保留。", 387, 23,
            if (error == null) ReviewInk.mint else ReviewInk.warning)
        listOf("本局剩余" to "${displayed.balance}",
            "放弃损失" to if (displayed.lostGold == 0) "0" else "−${displayed.lostGold}",
            "实际带回" to "${displayed.carriedGold}").forEachIndexed { index, (label, value) ->
            val x = 355 + index * 300
            Caption(label, x, 442, 23, ReviewInk.mint)
            Caption("$value 金币", x, 477, 28, if (index == 1) ReviewInk.warning else ReviewInk.gold, bold = true)
        }
        Action("确认放弃", 685, 543, 230, 55, { onConfirm(displayed) }, ReviewTone.Danger)
    }
}
