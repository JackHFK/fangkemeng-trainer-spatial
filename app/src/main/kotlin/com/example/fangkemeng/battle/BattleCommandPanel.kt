package com.example.fangkemeng.battle

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fangkemeng.model.*
import com.example.fangkemeng.ui.PokeButton
import com.example.fangkemeng.ui.PokeColors
import com.example.fangkemeng.ui.art.*
import com.pico.spatial.ui.design.Text

private val PanelWidth = 480.dp
private val ReviewedCommandWidth = 512.dp
private val FullCommandContentHeight = 356.dp
private val NoticeContentHeight = 136.dp
private val StatusWidth = 422.dp
private val HudHealth = Color(0xFF80BD8C) // design-style: fixed-figma-color E01 生命条颜色
private val HudLowHealth = Color(0xFFD08A54) // design-style: fixed-figma-color E01 低生命条颜色
private val HudHealthTrack = Color(0xFF132E27) // design-style: fixed-figma-color E01 生命条底槽

internal enum class CommandCardSize { Standard, Select, Notice, Full }

private val BattleController.hasBagActions: Boolean
    get() = companionAssistReady || items.any { it.kind == ItemKind.HP_POTION || it.kind == ItemKind.REVIVE }

@Composable
internal fun rememberBattleBag(
    controller: BattleController, initiallyOpen: Boolean = false, panelVisible: Boolean = true,
) = remember(controller, controller.switchMenuVisible, controller.resolving, controller.phase, panelVisible) {
    mutableStateOf(initiallyOpen)
}

internal fun BattleController.commandCardSize(hasFallbackThrow: Boolean, itemsOpen: Boolean): CommandCardSize = when {
    exitConfirmationVisible -> CommandCardSize.Full
    phase == GamePhase.ARENA_IDLE || enemyReplacing -> CommandCardSize.Notice
    phase == GamePhase.BATTLE_SETUP && hasFallbackThrow -> CommandCardSize.Full
    phase == GamePhase.BATTLE_TURN && switchMenuVisible -> CommandCardSize.Full
    phase == GamePhase.BATTLE_TURN -> when {
        charging -> CommandCardSize.Full
        resolving -> CommandCardSize.Notice
        itemsOpen -> if (hasBagActions) CommandCardSize.Standard else CommandCardSize.Full
        else -> CommandCardSize.Select
    }
    else -> CommandCardSize.Standard
}

/** 战斗指令沿用皮革手册与珐琅徽章；显隐、空间位置继续由战斗 Stage 负责。 */
@Composable
fun BattleCommandPanel(
    controller: BattleController,
    onSelectMove: (Move) -> Unit,
    onOpenSwitch: () -> Unit,
    onSwitchTo: (Int) -> Unit,
    onCloseSwitch: () -> Unit,
    onUsePotion: () -> Unit,
    onUseRevive: () -> Unit,
    onAssist: () -> Unit,
    modifier: Modifier = Modifier,
    onReturnToMap: (() -> Unit)? = null,
    onFallbackThrow: (() -> Unit)? = null,
    bagOpen: MutableState<Boolean> = rememberBattleBag(controller),
) {
    var itemsOpen by bagOpen
    val inTurn = controller.phase == GamePhase.BATTLE_TURN
    val modal = when {
        controller.exitConfirmationVisible -> BattleCommandOverlay.Exit
        itemsOpen && inTurn && !controller.resolving && !controller.charging ->
            if (controller.hasBagActions) BattleCommandOverlay.Bag else BattleCommandOverlay.EmptyBag
        controller.switchMenuVisible -> BattleCommandOverlay.Switch
        else -> BattleCommandOverlay.None
    }
    AnimatedContent(modal, modifier = modifier, transitionSpec = {
        val enter = if (targetState == BattleCommandOverlay.None) EnterTransition.None
            else fadeIn(tween(POPUP_MS, easing = ReviewEaseOut))
        val exit = if (initialState == BattleCommandOverlay.None) ExitTransition.None
            else fadeOut(tween(POPUP_MS, easing = ReviewEaseOut))
        enter togetherWith exit
    }, label = "战斗弹层") { shown ->
    val cardSize = if (shown != BattleCommandOverlay.None) CommandCardSize.Full
        else if (modal != BattleCommandOverlay.None && inTurn) CommandCardSize.Select
        else controller.commandCardSize(onFallbackThrow != null, itemsOpen)
    Box {
    if (cardSize == CommandCardSize.Select) {
        SelectionCard(controller, onSelectMove, onOpenSwitch, { itemsOpen = true },
            onSave = if (onReturnToMap != null) controller::requestExitBattle else null, modifier = Modifier)
    } else {
    val art = when (cardSize) {
        CommandCardSize.Notice -> com.example.fangkemeng.R.drawable.review_battle_notice
        CommandCardSize.Full -> com.example.fangkemeng.R.drawable.review_battle_command
        else -> null
    }
    BattleReviewPlate(art) {
        val width = if (cardSize == CommandCardSize.Standard) PanelWidth else ReviewedCommandWidth
        Column(Modifier.width(width).padding(14.dp)) {
            when {
                shown == BattleCommandOverlay.Exit -> ExitConfirmation(
                    controller::cancelExitBattle,
                    { onReturnToMap?.let { controller.confirmExitBattle(it) } },
                    controller.exitSaveFailed,
                )
                controller.enemyReplacing -> CommandNotice("对手派出 ${controller.enemyName}", "等待本场动作完成")
                shown == BattleCommandOverlay.Bag ->
                        ItemSheet(controller, { onUsePotion(); itemsOpen = false },
                            { onUseRevive(); itemsOpen = false }, { onAssist(); itemsOpen = false },
                            { itemsOpen = false })
                shown == BattleCommandOverlay.EmptyBag -> EmptyBagCard { itemsOpen = false }
                shown == BattleCommandOverlay.Switch -> SwitchSheet(controller,
                    { onSwitchTo(it); itemsOpen = false }, onCloseSwitch)
                controller.phase == GamePhase.BATTLE_SETUP ->
                    if (onFallbackThrow != null) {
                        FallbackThrowCard(onFallbackThrow, onReturnToMap, controller.canReturnToMap)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                BrandTitle("握拳抓球", Modifier, 22.sp, 3.dp, 2.dp,
                                    androidx.compose.ui.text.style.TextAlign.Start)
                                Text("挥手松开，投向擂台。", color = ReviewInk.mint, fontSize = 16.sp,
                                    modifier = Modifier.padding(top = 6.dp))
                            }
                            GameImage(com.example.fangkemeng.R.drawable.review_throw, Modifier.size(70.dp), crop = false)
                        }
                        if (onReturnToMap != null) ReviewButton("返回路线", onReturnToMap,
                            Modifier.fillMaxWidth().padding(top = 10.dp).height(42.dp), enabled = controller.canReturnToMap)
                    }
                inTurn && controller.charging -> ChargeRow(controller)
                inTurn && controller.resolving -> CommandNotice("对手行动中…", "等待本场动作完成")
                controller.phase == GamePhase.ARENA_IDLE -> CommandNotice("对手入场中…", showLockedReturn = onReturnToMap != null)
            }
        }
    }
    }
      if (shown != modal) ReviewInputShield()
    }
    }
}

private enum class BattleCommandOverlay { None, Exit, Bag, EmptyBag, Switch }

@Composable
private fun CommandNotice(title: String, detail: String? = null, showLockedReturn: Boolean = false) {
    // E03、E06、E07 共用短卡；只有举球入场显示禁用的返回按钮。
    Box(Modifier.fillMaxWidth().height(NoticeContentHeight).padding(horizontal = 11.dp)) {
        BrandTitle(title, Modifier.padding(top = 9.dp), 30.sp, 5.dp, 3.dp,
            androidx.compose.ui.text.style.TextAlign.Start)
        if (detail != null) Text(detail, Modifier.padding(top = 68.dp),
            color = ReviewInk.mint, fontSize = 22.sp, maxLines = 1)
        if (showLockedReturn) {
            // 入场只展示禁用提示，避免原生按钮再次压暗确认稿里的灰绿底板和文字。
            Box(Modifier.padding(top = 70.dp).fillMaxWidth().height(58.dp)
                .semantics(mergeDescendants = true) { role = Role.Button; disabled() },
                contentAlignment = Alignment.Center) {
                ReviewPlate(ReviewTone.Off, Modifier.matchParentSize())
                Text("返回路线", color = ReviewTone.Off.ink, fontSize = 24.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun FallbackThrowCard(onThrow: () -> Unit, onReturn: (() -> Unit)?, enabled: Boolean) {
    Box(Modifier.fillMaxWidth().height(FullCommandContentHeight).padding(horizontal = 11.dp)) {
        BrandTitle("未检测到右手", Modifier.padding(top = 9.dp), 32.sp, 5.dp, 3.dp,
            androidx.compose.ui.text.style.TextAlign.Start)
        Text("可按按钮投球。", Modifier.padding(top = 65.dp),
            color = ReviewInk.mint, fontSize = 23.sp, maxLines = 1)
        GameImage(com.example.fangkemeng.R.drawable.review_throw,
            Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 22.dp)
                .size(width = 94.dp, height = 110.dp), crop = false)
        ReviewButton("投球", onThrow, Modifier.padding(top = 162.dp).fillMaxWidth().height(73.dp),
            ReviewTone.Gold, enabled = enabled, font = 27)
        if (onReturn != null) ReviewButton("返回路线", onReturn,
            Modifier.padding(top = 252.dp).width(318.dp).height(58.dp), enabled = enabled, font = 25)
    }
}

@Composable
private fun ExitConfirmation(onCancel: () -> Unit, onConfirm: () -> Unit, failed: Boolean) {
    // E12 / E13 在同一底板原位切换，关闭始终在右上角。
    Box(Modifier.fillMaxWidth().height(FullCommandContentHeight).padding(horizontal = 11.dp)) {
        BrandTitle(if (failed) "保存失败" else "保存并返回路线？", Modifier.padding(top = 9.dp, end = 45.dp),
            31.sp, 5.dp, 3.dp, androidx.compose.ui.text.style.TextAlign.Start)
        Text(if (failed) "当前回合仍在，可重试保存。" else "保留当前回合并返回路线。", Modifier.padding(top = 97.dp),
            color = if (failed) ReviewInk.warning else ReviewInk.mint, fontSize = 26.sp, maxLines = 1)
        ReviewButton("保存并返回路线", onConfirm,
            Modifier.padding(top = 191.dp).fillMaxWidth().height(76.dp), ReviewTone.Gold, font = 27)
        ReviewClose("关闭保存确认", Modifier.align(Alignment.TopEnd).size(44.dp), onClose = onCancel)
    }
}

@Composable
private fun SelectionCard(
    controller: BattleController, onSelectMove: (Move) -> Unit, onOpenSwitch: () -> Unit,
    onOpenBag: () -> Unit, onSave: (() -> Unit)?, modifier: Modifier,
) {
    // E01 的三层共用一块附件；底部留出真实按钮间隙。
    Column(modifier.width(ReviewedCommandWidth), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlayerSummary(controller)
        MoveGrid(controller, onSelectMove)
        Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BattleMenuButton(BattleMenuAction.Switch, Modifier.weight(1f), onOpenSwitch,
                enabled = controller.playerParty.any { !it.fainted && !it.active })
            BattleMenuButton(BattleMenuAction.Bag, Modifier.weight(1f), onOpenBag)
            if (onSave != null) BattleMenuButton(BattleMenuAction.Save, Modifier.weight(1f), onSave,
                enabled = controller.canReturnToMap)
        }
    }
}

@Composable
private fun PlayerSummary(controller: BattleController) {
    Box(Modifier.fillMaxWidth().height(63.dp)) {
        ReviewPlate(ReviewTone.Jade, Modifier.matchParentSize())
        PlayerVitals(controller, Modifier.fillMaxSize().padding(horizontal = 13.dp))
    }
}

/** 展开／收起共用左身份、右上生命、右下能量。 */
@Composable
private fun PlayerVitals(controller: BattleController, modifier: Modifier) {
    val ratio = hpRatio(controller.playerHp, controller.playerMaxHp)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.weight(0.45f), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            controller.battle?.player?.species?.creatureId?.let { CreaturePortrait(it, Modifier.size(42.dp)) }
            Column {
                Text(controller.playerName, color = ReviewInk.cream, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                controller.playerStatus?.let { StatusTag(it) }
            }
        }
        Column(Modifier.weight(0.55f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val shape = RoundedCornerShape(8.dp)
                Box(Modifier.weight(1f).height(18.dp).background(HudHealthTrack, shape).padding(2.dp)) {
                    Box(Modifier.fillMaxWidth(ratio).fillMaxHeight()
                        .background(if (ratio <= .25f) HudLowHealth else HudHealth, shape))
                }
                Text("${controller.playerHp}/${controller.playerMaxHp}", color = ReviewInk.cream,
                    fontSize = 16.sp, maxLines = 1)
            }
            EnergyBeans(controller.playerEnergy, controller.playerMaxEnergy, "当前能量", DpSize(15.dp, 9.dp), 5.dp)
        }
    }
}

@Composable
private fun MoveGrid(controller: BattleController, onSelectMove: (Move) -> Unit) {
    val moves = controller.playerMoves()
    Box(Modifier.fillMaxWidth().height(178.dp)) {
        ReviewPlate(ReviewTone.Dark, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(118.dp))
        Row(Modifier.fillMaxSize().padding(horizontal = 7.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            moves.forEach { move ->
                MoveTile(move, controller.playerEnergy >= move.cost, { onSelectMove(move) }, Modifier.weight(1f))
            }
            repeat((3 - moves.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun MoveTile(move: Move, available: Boolean, onSelect: () -> Unit, modifier: Modifier) {
    var focused by remember(move.name, available) { mutableStateOf(false) }
    Box(modifier.fillMaxHeight()) {
        val card = Modifier.padding(top = 9.dp).fillMaxWidth().height(141.dp)
        val art: @Composable BoxScope.() -> Unit = {
            Text(move.name, Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp),
                color = ReviewInk.ink, fontSize = 23.sp, maxLines = 1)
            MoveEmblem(move, Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
                .size(75.dp).alpha(if (available) 1f else .52f))
            Box(Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 10.dp)
                .clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                ReviewPlate(ReviewTone.Jade, Modifier.matchParentSize())
                Text(move.element.displayName, Modifier.padding(horizontal = 5.dp), color = ReviewInk.cream,
                    fontSize = 13.sp, maxLines = 1)
            }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 34.dp)) {
                EnergyBeans(move.cost, move.cost, "${move.name}消耗", DpSize(17.dp, 10.dp), 5.dp, onPaper = true)
            }
        }
        if (available) {
            ReviewControl(onSelect, card.onFocusChanged { focused = it.hasFocus }, ReviewTone.Paper) { art() }
            if (focused) Canvas(card) {
                val inset = 2.dp.toPx()
                drawRoundRect(ReviewInk.gold, Offset(inset, inset), Size(size.width-2*inset, size.height-2*inset),
                    CornerRadius(11.dp.toPx()), style = Stroke(3.dp.toPx()))
                drawPath(Path().apply {
                    moveTo(size.width / 2f - 7.dp.toPx(), 0f)
                    lineTo(size.width / 2f + 7.dp.toPx(), 0f)
                    lineTo(size.width / 2f, 8.dp.toPx()); close()
                }, ReviewInk.gold)
            }
        } else {
            Box(card.semantics(mergeDescendants = true) {
                role = Role.Button; disabled(); stateDescription = "能量不足"
            }) {
                // 退色纸面盖在同形底板上，避免上半透出擂台、下半透出招式托板。
                ReviewPlate(ReviewTone.Off, Modifier.matchParentSize())
                ReviewPlate(ReviewTone.Paper, Modifier.matchParentSize().alpha(.67f))
                art()
            }
            GameLock(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(16.dp), ReviewInk.cream)
        }
    }
}

private enum class BattleMenuAction(val label: String) { Switch("换伙伴"), Bag("背包"), Save("保存并返回") }

@Composable
private fun BattleMenuButton(action: BattleMenuAction, modifier: Modifier, onClick: () -> Unit, enabled: Boolean = true) {
    ReviewControl(onClick, modifier.fillMaxHeight(), ReviewTone.Jade, enabled) { ink ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            BattleMenuGlyph(action, ink, Modifier.size(23.dp))
            Text(action.label, color = ink, fontSize = 20.sp, maxLines = 1)
        }
    }
}

@Composable
private fun BattleMenuGlyph(action: BattleMenuAction, ink: Color, modifier: Modifier) {
    // 用 R3/E01 的双箭头、背包和折线箭头，图形不进入按钮语义。
    Canvas(modifier) {
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) =
            drawLine(ink, Offset(x0*size.width, y0*size.height), Offset(x1*size.width, y1*size.height),
                size.width*.10f, StrokeCap.Round)
        when (action) {
            BattleMenuAction.Switch -> {
                line(.10f,.29f,.90f,.29f); line(.90f,.29f,.69f,.09f); line(.90f,.29f,.69f,.47f)
                line(.90f,.73f,.10f,.73f); line(.10f,.73f,.31f,.55f); line(.10f,.73f,.31f,.92f)
            }
            BattleMenuAction.Bag -> {
                val stroke = Stroke(size.width * .10f)
                drawRoundRect(ink, Offset(size.width*.18f,size.height*.31f), Size(size.width*.64f,size.height*.59f),
                    CornerRadius(size.width*.13f), style = stroke)
                drawRoundRect(ink, Offset(size.width*.32f,size.height*.10f), Size(size.width*.36f,size.height*.22f),
                    CornerRadius(size.width*.09f), style = stroke)
                line(.34f,.55f,.66f,.55f)
            }
            BattleMenuAction.Save -> {
                line(.19f,.12f,.19f,.65f); line(.19f,.65f,.83f,.65f)
                line(.83f,.65f,.62f,.44f); line(.83f,.65f,.62f,.86f)
            }
        }
    }
}

@Composable
private fun ChargeRow(controller: BattleController) {
    val canBoost = controller.canBoostCharge
    val progress = controller.chargeProgress.coerceIn(0f, 1f)
    val cost = controller.currentCastEnergyCost
    val extra = cost - (controller.pendingMove?.cost ?: 0)
    val name = controller.pendingMove?.name ?: "施法"
    val mode = if (canBoost) "强化" else "普通施法"
    // E04 / E05 使用同一尺寸的底板和文字位置；普通施法保留留白。
    Box(Modifier.fillMaxWidth().height(FullCommandContentHeight).padding(horizontal = 11.dp)) {
        BrandTitle("$name · $mode", Modifier.padding(top = 9.dp), 32.sp, 5.dp, 3.dp,
            androidx.compose.ui.text.style.TextAlign.Start)
        Text(if (canBoost) "挥右手蓄力，握拳释放" else "握拳释放", Modifier.padding(top = 76.dp),
            color = ReviewInk.mint, fontSize = 26.sp, maxLines = 1)
        Row(Modifier.padding(top = 148.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (extra > 0) "强化消耗" else "本招消耗", Modifier.width(242.dp),
                color = ReviewInk.cream, fontSize = 23.sp)
            EnergyBeans(cost, cost, "本次施法消耗", DpSize(28.dp, 18.dp), 8.dp, emphasized = true)
        }
        if (canBoost) {
            Canvas(Modifier.padding(top = 237.dp).fillMaxWidth().height(23.dp).semantics {
                contentDescription = "蓄力进度"
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
            }) {
                val stroke = 1.8.dp.toPx()
                drawRoundRect(ReviewInk.mint, Offset(stroke / 2, stroke / 2),
                    Size(size.width - stroke, size.height - stroke),
                    CornerRadius(size.height / 2), style = Stroke(stroke))
                val inset = 2 * stroke
                val fill = (size.width - 2 * inset) * progress
                if (fill > 0f) drawRoundRect(ReviewInk.gold, Offset(inset, inset),
                    Size(fill, size.height - 2 * inset), CornerRadius(size.height / 2 - inset))
            }
        }
    }
}

@Composable
private fun SwitchSheet(controller: BattleController, onSwitchTo: (Int) -> Unit, onClose: () -> Unit) {
    // E08/E09 共用队员行、底板和页脚位置；只有主动换人可以返回。
    Box(Modifier.fillMaxWidth().height(FullCommandContentHeight).padding(horizontal = 11.dp)) {
        BrandTitle(if (controller.forceSwitch) "必须换伙伴" else "换伙伴",
            Modifier.padding(top = 9.dp), 32.sp, 5.dp, 3.dp, androidx.compose.ui.text.style.TextAlign.Start)
        Column(Modifier.fillMaxWidth().padding(top = 73.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            controller.playerParty.forEach { slot ->
                val row = Modifier.fillMaxWidth().height(57.dp)
                val id = controller.battle?.playerTeam?.getOrNull(slot.index)?.species?.creatureId
                val details: @Composable (Color) -> Unit = { ink ->
                    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 27.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            ReviewPlate(ReviewTone.Jade, Modifier.matchParentSize())
                            if (id != null) CreaturePortrait(id, Modifier.size(38.dp))
                        }
                        Text(slot.name, Modifier.weight(1f).padding(start = 16.dp, end = 8.dp),
                            color = ink, fontSize = 24.sp, maxLines = 1)
                        Text(when {
                            slot.fainted -> "已倒下"
                            slot.active -> "出战中"
                            else -> "${slot.hp}/${slot.maxHp}"
                        }, color = ink, fontSize = 22.sp, maxLines = 1)
                    }
                }
                if (slot.fainted || slot.active) {
                    // 禁选行没有点击动作，但状态文字仍保持可读。
                    Box(row.semantics(mergeDescendants = true) { role = Role.Button; disabled() },
                        contentAlignment = Alignment.Center) {
                        ReviewPlate(ReviewTone.Off, Modifier.matchParentSize())
                        details(ReviewTone.Off.ink)
                    }
                } else {
                    ReviewControl({ onSwitchTo(slot.index) }, row, ReviewTone.Paper) { details(it) }
                }
            }
        }
        if (controller.forceSwitch) {
            Text("选择一位还能战斗的伙伴", Modifier.padding(top = 287.dp),
                color = ReviewInk.mint, fontSize = 23.sp, maxLines = 1)
        } else {
            ReviewClose("关闭换伙伴", Modifier.align(Alignment.TopEnd).size(44.dp), onClose = onClose)
        }
    }
}

@Composable
private fun ItemSheet(
    controller: BattleController, onUsePotion: () -> Unit, onUseRevive: () -> Unit,
    onAssist: () -> Unit, onClose: () -> Unit,
) {
    val potions = controller.items.count { it.kind == ItemKind.HP_POTION }
    val revives = controller.items.count { it.kind == ItemKind.REVIVE }
    val hasFainted = controller.playerParty.any { it.fainted }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BrandTitle("背包", Modifier.weight(1f), 25.sp, 4.dp, 2.dp, androidx.compose.ui.text.style.TextAlign.Start)
            ReviewClose("关闭背包", Modifier.size(44.dp), onClose = onClose)
        }
        if (potions > 0) ItemRow("伤药", potions,
            if (controller.playerHp >= controller.playerMaxHp) "生命已满" else "回复 35 生命",
            controller.playerHp < controller.playerMaxHp, onUsePotion)
        if (revives > 0) ItemRow("复活符", revives,
            if (hasFainted) "复活伙伴，回复 50% 生命" else "无倒下伙伴", hasFainted, onUseRevive)
        if (controller.companionAssistReady) ItemRow("伙伴援助", 1, "回复 22 生命", true, onAssist)
    }
}

@Composable
private fun EmptyBagCard(onClose: () -> Unit) {
    // E11 不和有物资的背包共用行高，右上角关闭保持一致。
    Box(Modifier.fillMaxWidth().height(FullCommandContentHeight).padding(horizontal = 11.dp)) {
        BrandTitle("背包为空", Modifier.padding(top = 9.dp), 32.sp, 5.dp, 3.dp,
            androidx.compose.ui.text.style.TextAlign.Start)
        Text("没有可用的战斗物资。", Modifier.padding(top = 106.dp), color = ReviewInk.mint, fontSize = 26.sp, maxLines = 1)
        ReviewClose("关闭背包", Modifier.align(Alignment.TopEnd).size(44.dp), onClose = onClose)
    }
}

@Composable
private fun ItemRow(title: String, count: Int, detail: String, enabled: Boolean, onClick: () -> Unit) {
    ReviewControl(onClick, Modifier.fillMaxWidth().height(52.dp), ReviewTone.Paper, enabled) { ink ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (title == "伙伴援助") title else "$title ×$count", Modifier.weight(1f),
                color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = ink, fontSize = 14.sp)
        }
    }
}

/** E18：头像、生命和能量保留在右下，只在选招时展开操作。 */
@Composable
fun BattleStatusStrip(controller: BattleController, modifier: Modifier = Modifier) {
    BattleReviewPlate(com.example.fangkemeng.R.drawable.review_battle_status, modifier) {
        Column(Modifier.size(StatusWidth, 130.dp).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.End) {
            PlayerVitals(controller, Modifier.fillMaxWidth().height(57.dp))
            Text("张开左手选招", Modifier.padding(top = 9.dp), color = ReviewInk.mint, fontSize = 18.sp, maxLines = 1)
        }
    }
}

@Composable
internal fun EnemyPlate(controller: BattleController) {
    val creatureId = controller.enemyCreatureId ?: return
    val hp = controller.enemyHp
    val maxHp = controller.enemyMaxHp
    val ratio = hpRatio(hp, maxHp)
    // 附件继续跟随敌方头部；等比绘制 R5 牌面，对称留边只用于阴影。
    with(ReviewLayout(1.4.dp)) {
        Box(Modifier.size(d(271), d(98)), contentAlignment = Alignment.Center) {
            GameImage(com.example.fangkemeng.R.drawable.review_battle_enemy, Modifier.matchParentSize(), crop = false)
            Box(Modifier.size(d(239), d(66))) {
                CreaturePortrait(creatureId, rect(15, 14, 31, 31))
                Row(rect(62, 4, 165, 28), horizontalArrangement = Arrangement.spacedBy(d(5)),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(controller.enemyName, Modifier.weight(1f), color = ReviewInk.ink,
                        fontSize = type(17), fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    controller.enemyStatus?.let { StatusTag(it) }
                    Text("等级 ${controller.enemyLevel}", color = ReviewInk.muted, fontSize = type(13), maxLines = 1)
                }
                val shape = RoundedCornerShape(d(3))
                Box(rect(64, 40, 156, 10).background(ReviewInk.ink.copy(alpha = .14f), shape).semantics {
                    contentDescription = "敌方生命"
                    progressBarRangeInfo = ProgressBarRangeInfo(ratio, 0f..1f)
                }) {
                    Box(Modifier.fillMaxWidth(ratio).fillMaxHeight().background(PokeColors.hpColor(ratio), shape))
                }
            }
        }
    }
}

@Composable
private fun StatusTag(status: StatusEffect) {
    val color: Color = when (status) {
        StatusEffect.BURN -> PokeColors.BrandRed
        StatusEffect.POISON -> PokeColors.Poison
        StatusEffect.PARALYZE -> PokeColors.TextMid
    }
    Box(Modifier.background(color).padding(horizontal = 5.dp, vertical = 3.dp)) {
        Text(status.displayName, color = PokeColors.PaperText, fontSize = 11.sp)
    }
}

private fun hpRatio(hp: Int, maxHp: Int) = if (maxHp <= 0) 0f else (hp.toFloat() / maxHp).coerceIn(0f, 1f)
