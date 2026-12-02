package com.example.fangkemeng.model

/** 界面和结算共用同一报价；损失由余额与实付额推导。 */
internal data class RetreatOffer(val runId: String, val balance: Int, val carriedGold: Int) {
    val lostGold: Int get() = balance - carriedGold
}
