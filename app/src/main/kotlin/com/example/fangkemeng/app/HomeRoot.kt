package com.example.fangkemeng.app

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.example.fangkemeng.model.*
import com.example.fangkemeng.ui.FangkemengTheme
import com.example.fangkemeng.ui.art.*
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import kotlinx.coroutines.launch

/** 营地、准备、路线和结算共用主窗口；只有路线的显式入口打开 Stage。 */
@Composable
internal fun HomeRoot(navigation: GameNavigationState = GameNavigationState) {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val profile = PlayerState.profile
    val revision = PlayerState.revision
    var feedback by remember(navigation.destination) { mutableStateOf<String?>(null) }
    var openingBattle by remember { mutableStateOf(false) }
    var retreatOffer by remember { mutableStateOf<RetreatOffer?>(null) }
    var retreatError by remember(retreatOffer) { mutableStateOf<String?>(null) }
    LaunchedEffect(navigation.destination) {
        if (navigation.destination != HomeDestination.Camp) retreatOffer = null
    }
    fun arriveAtCamp() {
        navigation.showDestination(HomeDestination.Camp)
    }
    FangkemengTheme {
        HomeContent(
            profile = profile, stateRevision = revision, navigation = navigation,
            entry = PlayerState.entry,
            onEnter = { create ->
                (navigation.destination == HomeDestination.Title && PlayerState.enter(create)).also {
                    if (it) arriveAtCamp()
                }
            },
            onRetryEntry = PlayerState::reload,
            onStart = { runId ->
                (navigation.destination == HomeDestination.Title && PlayerState.startChallenge(runId)).also {
                    if (it) arriveAtCamp()
                }
            },
            onOpenGrowth = {
                (navigation.destination == HomeDestination.Title &&
                    PlayerState.enter(create = PlayerState.entry == SaveEntry.Empty)).also {
                    if (it) navigation.showDestination(HomeDestination.Growth)
                }
            },
            feedback = feedback,
            onChallenge = {
                when {
                    profile.run.active -> navigation.showDestination(HomeDestination.Route)
                    PreparationDraft.validationIssue(profile, profile.party, profile.loadouts) != null ->
                        navigation.showDestination(HomeDestination.Preparation(PreparationPurpose.START_CHALLENGE))
                    PlayerState.transact {
                        if (it.run.completed) it.startNewRun()
                        CampaignFlow.beginRun(it)
                    } -> navigation.showDestination(HomeDestination.Route)
                    else -> feedback = "挑战未保存，请重试。"
                }
            },
            onConfirmPreparation = { party, loadouts, purpose ->
                // 返回营地之后，旧手册的确认动作不再能写档。
                if ((navigation.destination as? HomeDestination.Preparation)?.purpose == purpose &&
                    PlayerState.transact { it.commitPreparation(party, loadouts) }) PlayerState.profile else null
            },
            onEnterBattle = { node ->
                val run = profile.run
                if (openingBattle || !run.active || run.pendingRewardNode != null) {
                    RouteEntryResult.Ignored
                } else {
                    val accepted = PlayerState.profile.run.let { latest ->
                        latest.id == run.id && latest.active && latest.pendingRewardNode == null &&
                            latest.currentNode == node
                    } || PlayerState.transact { CampaignFlow.selectNextNode(it, run.id, node.index) }
                    if (accepted) {
                        openingBattle = true
                        scope.launch {
                            try {
                                navigator.openStage(id = BATTLE_STAGE_ID, style = StageStyle.Mixed)
                            } finally {
                                openingBattle = false
                            }
                        }
                        RouteEntryResult.Opening
                    } else {
                        RouteEntryResult.Rejected
                    }
                }
            },
            onClaimReward = { runId, node, choice, replace ->
                val claimed = navigation.destination == HomeDestination.Route &&
                    PlayerState.transact { CampaignFlow.pickReward(it, runId, node, choice, replace) }
                if (claimed && PlayerState.profile.run.phase == RunPhase.WON) {
                    navigation.showDestination(HomeDestination.RunResult(RunResultReason.CLEARED))
                }
                claimed
            },
            onTrain = { id, level -> navigation.destination == HomeDestination.Growth &&
                PlayerState.transact { CampaignFlow.trainPartner(it, id, level) } },
            onRecruit = { entry -> navigation.destination == HomeDestination.Growth &&
                PlayerState.transact { CampaignFlow.recruitPartner(it, entry.id) } },
            onPurchaseSupply = { entry ->
                PlayerState.transact { CampaignFlow.purchaseSupply(it, profile.run.id, entry.id) }
            },
            onAbandon = {
                if (retreatOffer == null && navigation.destination == HomeDestination.Camp) {
                    retreatOffer = CampaignFlow.quoteRetreat(PlayerState.profile.run)
                    feedback = if (retreatOffer == null) "无法获取本局报价，请重试。" else null
                }
            },
            campOverlay = {
                RetreatSheet(retreatOffer, retreatError, onCancel = { retreatOffer = null },
                    onConfirm = confirm@{ offer ->
                        // 旧控件回调可能在关窗后到达，不允许它处理下一张报价。
                        if (retreatOffer !== offer || navigation.destination != HomeDestination.Camp) return@confirm
                        if (PlayerState.transact { CampaignFlow.abandonRun(it, offer) }) {
                            retreatOffer = null
                            navigation.showDestination(HomeDestination.RunResult(RunResultReason.ABANDONED))
                        } else if (CampaignFlow.quoteRetreat(PlayerState.profile.run) != offer) {
                            retreatOffer = null
                            feedback = "本局金币已变化，请重新查看报价。"
                        } else {
                            retreatError = "未保存，挑战仍保留。请重试。"
                        }
                    })
            },
        )
    }
}

/** 普通截图宿主复用这份原生布局。 */
@Composable
internal fun HomeContent(
    profile: PlayerProfile,
    stateRevision: Int = 0,
    navigation: GameNavigationState = GameNavigationState,
    onConfirmPreparation: (List<CreatureId>, Map<CreatureId, List<String>>, PreparationPurpose) -> PlayerProfile?,
    onEnterBattle: (MapNode) -> RouteEntryResult,
    onClaimReward: (String, Int, String, String?) -> Boolean = { _, _, _, _ -> false },
    entry: SaveEntry = SaveEntry.Empty,
    onEnter: (Boolean) -> Boolean = { false },
    onRetryEntry: () -> Unit = {},
    onStart: (String?) -> Boolean = { false },
    onOpenGrowth: () -> Boolean = { false },
    onChallenge: () -> Unit = {},
    feedback: String? = null,
    onTrain: (CreatureId, Int) -> Boolean = { _, _ -> false },
    onRecruit: (ShopEntry) -> Boolean = { false },
    onPurchaseSupply: (ShopEntry) -> Boolean = { false },
    onAbandon: (() -> Unit)? = null,
    campOverlay: @Composable () -> Unit = {},
) {
    val destination = navigation.destination
    val pages: @Composable () -> Unit = {
    ReviewScreens(destination) { shown -> when (shown) {
        HomeDestination.Title -> TitleContent(entry, onEnter, onRetryEntry, onStart, onOpenGrowth)
        HomeDestination.Growth -> GrowthContent(profile, stateRevision, onTrain, onRecruit,
            onClose = { navigation.showDestination(HomeDestination.Title) })
        HomeDestination.Camp -> CampHomeContent(profile, stateRevision,
            onChallenge = onChallenge,
            onManage = { navigation.showDestination(HomeDestination.Preparation(PreparationPurpose.MANAGE_PARTNERS)) },
            onReturnToTitle = { navigation.showDestination(HomeDestination.Title) }, feedback = feedback,
            onAbandon = onAbandon, overlay = campOverlay)
        is HomeDestination.Preparation -> PreparationContent(profile, stateRevision, shown.purpose,
            onConfirm = onConfirmPreparation,
            onReturnToCamp = { navigation.showDestination(HomeDestination.Camp) })
        HomeDestination.Route -> JourneyHomeContent(profile, stateRevision, onEnterBattle,
            onClaimReward, onPurchaseSupply,
            onReturnToCamp = { navigation.showDestination(HomeDestination.Camp) })
        is HomeDestination.RunResult -> RunResultContent(profile, shown.reason) {
            navigation.showDestination(HomeDestination.Camp)
        }
    } }
    }
    // 普通导航始终保留同一个场景宿主，附件内容变化不重新生成环境。
    LanternSceneView(
        Modifier.fillMaxSize(),
        party = if (destination == HomeDestination.Title || destination == HomeDestination.Growth) profile.party
            else profile.battleSquad.party,
        page = when (destination) {
            HomeDestination.Title -> LanternPage.TITLE
            HomeDestination.Camp -> LanternPage.CAMP
            HomeDestination.Route -> LanternPage.ROUTE
            is HomeDestination.Preparation, HomeDestination.Growth -> LanternPage.BOOK
            else -> LanternPage.HIDDEN
        },
        overlay = pages,
    )
}

@Composable
internal fun HelpSheet(onClose: () -> Unit) {
    ReviewFrame { TitleGuide(onClose) }
}
