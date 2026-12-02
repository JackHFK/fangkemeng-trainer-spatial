package com.example.fangkemeng.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import com.example.fangkemeng.R
import com.example.fangkemeng.model.*
import com.example.fangkemeng.ui.PokeColors
import com.example.fangkemeng.ui.art.*
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Option
import com.pico.spatial.ui.design.OptionDefaults
import com.pico.spatial.ui.design.Text

private val HandbookWater = Color(0xFFD7E9E8) // design-style: fixed-figma-color B01 水属性标签
private val HandbookNormal = Color(0xFFE8E4D4) // design-style: fixed-figma-color B01 普通属性标签
private val HandbookRock = Color(0xFFF0DCBC) // design-style: fixed-figma-color B01 岩属性标签
private val HandbookFault = Color(0xFF8C451F) // design-style: fixed-figma-color B11 纸页上的保存失败提示

/** B01–B12。手册左右分栏，查看、设首发和提交仍是三个不同动作。 */
@Composable
internal fun PreparationContent(
    profile: PlayerProfile, stateRevision: Int, purpose: PreparationPurpose,
    onConfirm: (List<CreatureId>, Map<CreatureId, List<String>>, PreparationPurpose) -> PlayerProfile?,
    onReturnToCamp: () -> Unit,
) {
    val draft = remember(purpose) { PreparationDraft(profile) }
    var revision by remember { mutableIntStateOf(0) }
    remember(stateRevision) { draft.refreshRoster(profile) }
    val squad = profile.battleSquad
    var focus by remember { mutableStateOf(draft.party.firstOrNull() ?: squad.levels.keys.firstOrNull()) }
    var saveFailed by remember { mutableStateOf(false) }
    var leaveRequest by remember { mutableStateOf<Any?>(null) }
    val issue = remember(revision, stateRevision) { draft.issue }
    val dirty = remember(revision, stateRevision) { draft.hasChanges }
    val canSave = issue == null && dirty
    val selected = focus
    val selectedName = selected?.let { DemoData.speciesOf(it.name)?.name }.orEmpty()
    val roster = draft.party.distinct() + squad.levels.keys.filterNot { it in draft.party }
    fun changed() {
        revision++
        saveFailed = false
    }
    fun requestLeave() {
        if (leaveRequest != null) return
        if (!draft.hasChanges) onReturnToCamp() else leaveRequest = Any()
    }
    fun saveDraft(andLeave: Boolean) {
        if (draft.issue != null || !draft.hasChanges) return
        val saved = onConfirm(draft.orderedParty(), draft.loadouts.toMap(), purpose)
        leaveRequest = null
        saveFailed = saved == null
        if (saved != null) {
            // 立即采用已提交的快照，防止旧按钮回调重复保存。
            draft.refreshRoster(saved)
            revision++
            if (andLeave) onReturnToCamp()
        }
    }
    BackHandler(enabled = LocalReviewInput.current && leaveRequest == null, onBack = ::requestLeave)
          ReviewFrame { CampHeading("出战编队", "调整首发 · 选择招式") }
          ReviewForeground {
          WorkbookPaper()
          Box(Modifier.fillMaxSize().offset(y = d(92))) {
            GameImage(R.drawable.handbook_tab_active, rect(704, 115, 192, 57), crop = false)
            CenterCaption(if (profile.run.active) "本局名册" else "已解锁伙伴", 128, 24, ReviewInk.ink, bold = true)
            Caption("队伍 ${draft.party.size}/3", 388, 182, 34, ReviewInk.ink)
            Column(rect(378, 229, 377, 384).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(d(8))) {
                roster.forEach { id ->
                    BookOption(selected == id, { if (leaveRequest == null) focus = id }, Modifier.fillMaxWidth().height(d(122)),
                        showUnderline = true) {
                        Row(Modifier.fillMaxWidth().padding(start = d(12), end = d(6)),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.padding(start = d(16)).weight(1f)) {
                                Text(DemoData.speciesOf(id.name)?.name ?: id.name, color = ReviewInk.ink,
                                    fontSize = type(28), maxLines = 1)
                                val element = DemoData.speciesOf(id.name)?.element?.displayName.orEmpty()
                                Text(when (id) {
                                    draft.lead -> "首发 · 等级 ${squad.levelOf(id)} · $element"
                                    in draft.party -> "${squad.levelOf(id)} 级 · $element"
                                    else -> "名册 · 等级 ${squad.levelOf(id)}"
                                }, color = ReviewInk.muted, fontSize = type(20), maxLines = 1)
                            }
                            if (id == draft.lead) GameImage(R.drawable.handbook_lead_seal,
                                Modifier.size(d(43), d(45)), crop = false)
                        }
                    }
                }
            }
            if (selected != null) {
                val onTeam = selected in draft.party
                BookAction(if (onTeam) "移出队伍" else "加入队伍", rect(387, 632, 153, 50),
                    { if (leaveRequest == null && draft.togglePartner(selected)) changed() },
                    enabled = if (onTeam) draft.party.size > 1 else draft.party.size < 3,
                    size = 21)
                BookAction("设为首发", rect(555, 632, 193, 50), {
                    if (leaveRequest == null && draft.lead != selected) { draft.selectLead(selected); changed() }
                },
                    enabled = onTeam && draft.lead != selected, size = 23)
                val moves = draft.moves(selected)
                Caption("$selectedName · 招式 ${moves.size}/3", 837, 187, 26, ReviewInk.ink, bold = true)
                Text("威力", rect(1074, 215, 64, 23), color = ReviewInk.muted, fontSize = type(16),
                    textAlign = TextAlign.Center)
                Column(rect(838, 241, 361, 351).verticalScroll(rememberScrollState())) {
                    // 勾选只改变印章，不移动招式在纸面上的位置。
                    val options = DemoData.movesFor(selected)
                    val order = if (selected == CreatureId.WATER_TURTLE) {
                        // B01 的水龟顺序；只影响手册，不改变实际出招配置顺序。
                        val pageOrder = listOf("水泡", "龟壳冲撞", "潮汐", "咬碎", "缩壳")
                        options.sortedBy { pageOrder.indexOf(it.name).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }
                    } else options
                    order.forEach { move ->
                        val chosen = move.name in moves
                        key(move.name) {
                            BookOption(chosen, {
                                if (leaveRequest == null && draft.toggleMove(selected, move.name)) changed()
                            }, Modifier.fillMaxWidth().height(d(69)), enabled = chosen || moves.size < 3) {
                                HandbookMoveLine(move, chosen)
                            }
                        }
                    }
                }
            }
            val missing = selected?.let { PreparationDraft.MOVE_COUNT - draft.moves(it).size } ?: 0
            val message = when {
                missing > 0 && issue == "$selectedName：需选满 3 招" -> "${selectedName}还缺 $missing 招。"
                issue != null -> issue
                saveFailed -> "队伍未保存，当前修改已保留。"
                canSave && purpose == PreparationPurpose.START_CHALLENGE -> "保存后返回营地，再开始挑战。"
                else -> null
            }
            if (message != null) {
                Caption(message, 840, 625, 19, if (issue != null || saveFailed) HandbookFault else ReviewInk.muted,
                    width = 359)
            }
            if (issue != null) {
                DisabledSign("保存队伍", 946, 660, 252, 51, 24)
            } else {
                BookAction("保存队伍", rect(946, 660, 252, 51), {
                    if (leaveRequest == null) saveDraft(andLeave = false)
                }, enabled = canSave, highlighted = canSave, size = 24, goldPlate = true)
            }
          }
          WorkbookClose("关闭出战编队", ::requestLeave)
          ReviewPopup(leaveRequest, onClose = { leaveRequest = null }) { prompt ->
            HandbookLeavePrompt(canSave, onKeep = {
                if (leaveRequest === prompt) leaveRequest = null
            }, onDiscard = {
                if (leaveRequest === prompt) { leaveRequest = null; onReturnToCamp() }
            }, onSaveAndLeave = {
                if (leaveRequest === prompt) saveDraft(andLeave = true)
            })
          }
          }
}

@Composable
private fun ReviewLayout.HandbookMoveLine(move: Move, chosen: Boolean) {
    Box(Modifier.fillMaxSize()) {
        Row(rect(6, 3, 229, 28), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(d(10))) {
            Text(move.name, color = ReviewInk.ink, fontSize = type(24), fontWeight = FontWeight.Bold, maxLines = 1)
            val tag = when (move.element) {
                Element.WATER -> HandbookWater
                Element.ROCK, Element.FIRE, Element.ELECTRIC -> HandbookRock
                Element.GRASS -> PokeColors.MossPaper
                Element.NORMAL -> HandbookNormal
            }
            Text(move.element.displayName, Modifier.background(tag, RoundedCornerShape(d(5)))
                .padding(horizontal = d(8), vertical = d(2)), color = ReviewInk.ink, fontSize = type(14), maxLines = 1)
        }
        Box(at(6, 37)) {
            EnergyBeans(move.cost, move.cost, "${move.name}消耗", DpSize(d(14), d(9)), d(6), onPaper = true)
        }
        Box(rect(236, 0, 64, 56), contentAlignment = Alignment.Center) {
            Text(move.power.toString(), color = ReviewInk.ink, fontSize = type(28),
                fontWeight = FontWeight.Bold)
        }
        if (chosen) {
            GameImage(R.drawable.handbook_move_seal, rect(318, 13, 27, 30), crop = false)
        } else {
            Canvas(rect(324, 21, 15, 15)) {
                drawCircle(PokeColors.Sandline, style = androidx.compose.ui.graphics.drawscope.Stroke(d(1).toPx()))
            }
        }
        Spacer(rect(0, 66, 361, 1).background(PokeColors.Sandline.copy(alpha = .65f)))
    }
}

@Composable
private fun ReviewLayout.HandbookLeavePrompt(canSave: Boolean, onKeep: () -> Unit, onDiscard: () -> Unit,
    onSaveAndLeave: () -> Unit) {
    ReviewPlate(ReviewTone.Dark, rect(484, 300, 632, 296))
    CloseAt(1043, 310, "关闭离开确认", onKeep)
    DisplayTitle(if (canSave) "保存队伍修改？" else "放弃这次修改？", 335, 44)
    CenterCaption(if (canSave) "也可以不保存，直接返回营地。" else "当前配招未完成，暂不能保存。",
        423, 23, ReviewInk.mint)
    if (canSave) {
        Action("不保存返回", 600, 500, 180, 53, onDiscard, ReviewTone.Paper, size = 20)
        Action("保存并返回", 820, 500, 182, 53, onSaveAndLeave, ReviewTone.Gold, size = 20)
    } else {
        Action("不保存返回", 697, 500, 206, 56, onDiscard, ReviewTone.Paper, size = 21)
    }
}

@Composable
internal fun ReviewLayout.BookAction(label: String, modifier: Modifier, onClick: () -> Unit,
    enabled: Boolean = true, highlighted: Boolean = false, size: Int = 25, goldPlate: Boolean = false) {
    Button(onClick, modifier = modifier, enabled = enabled, shape = RectangleShape,
        contentPadding = PaddingValues(d(0)),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = ReviewInk.ink)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (goldPlate) {
                ReviewPlate(if (highlighted) ReviewTone.Gold else ReviewTone.Paper, Modifier.matchParentSize())
            } else {
                GameImage(if (highlighted) R.drawable.handbook_tab_active else R.drawable.handbook_tab_paper,
                    Modifier.matchParentSize(), crop = false)
            }
            Text(label, color = if (enabled) ReviewInk.ink else ReviewInk.muted, fontSize = type(size), maxLines = 1)
        }
    }
}

@Composable
internal fun ReviewLayout.WorkbookPaper() {
    // 剪掉旧书签标题，保留原纸页及护角；关闭键与纸页共用锚点。
    Box(rect(0, 204, 1600, 656).clipToBounds()) {
        GameImage(R.drawable.full_window_handbook, at(0, -112)
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .requiredSize(d(1600), d(900)), crop = false)
    }
}

@Composable
internal fun ReviewLayout.WorkbookClose(label: String, onClose: () -> Unit) = CloseAt(1205, 207, label, onClose)

@Composable
internal fun ReviewLayout.BookOption(selected: Boolean, onClick: () -> Unit, modifier: Modifier,
    enabled: Boolean = true, showUnderline: Boolean = false, content: @Composable () -> Unit) {
    // 保留禁用状态，但让 R5 灰章和墨色只由上层样式决定。
    if (!enabled) {
        Box(modifier.semantics(mergeDescendants = true) { disabled() }, contentAlignment = Alignment.CenterStart) {
            content()
        }
        return
    }
    Option(selected, { onClick() }, modifier = modifier,
        contentPadding = PaddingValues(d(0)), colors = OptionDefaults.optionColors(
            checkedContainerColor = Color.Transparent, checkedContentColor = ReviewInk.ink,
            unCheckedContainerColor = Color.Transparent, unCheckedContentColor = ReviewInk.ink)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            content()
            if (selected && showUnderline) Spacer(Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth().height(d(3)).background(ReviewInk.muted))
        }
    }
}
