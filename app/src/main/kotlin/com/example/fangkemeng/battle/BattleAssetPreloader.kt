package com.example.fangkemeng.battle

import android.util.Log
import com.example.fangkemeng.app.StartupClock
import com.example.fangkemeng.model.CreatureId
import com.example.fangkemeng.model.PlayerState
import com.example.fangkemeng.model.SceneCatalog
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.select

/** 首页先呈现，再按首页帧推进战斗资源预热；缓存由 SpatialVoxelArt 统一持有。 */
internal object BattleAssetPreloader {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val homes = mutableSetOf<Any>()
    private val frames = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null
    private var complete = false
    private var failed = false
    private var lastFrame = 0L
    private var windowStarted = 0L
    private var frameCount = 0
    private var maxGapMs = 0L

    fun homeFrame(owner: Any, party: List<CreatureId>) {
        homes.add(owner)
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastFrame != 0L) maxGapMs = maxOf(maxGapMs, now - lastFrame)
        lastFrame = now
        frameCount++
        if (windowStarted == 0L) windowStarted = now
        if (now - windowStarted >= 5000) {
            Log.println(Log.INFO, "FangkemengPreload",
                "homeFrames count=$frameCount spanMs=${now - windowStarted} maxGapMs=$maxGapMs complete=$complete")
            windowStarted = now
            frameCount = 0
            maxGapMs = 0
        }
        frames.trySend(Unit)
        if (complete || failed || job?.isActive == true) return
        job = scope.launch {
            val began = StartupClock.elapsed()
            val run = PlayerState.profile.run
            val next = listOfNotNull(run.currentNode).ifEmpty {
                run.availableNodes.ifEmpty { run.nodes.filter { it.depth == 1 } }
            }
            val keys = buildList {
                addAll(party.map { it.name })
                add("capsule")
                next.forEach { node ->
                    add(SceneCatalog.stageFor(node.arena).id)
                    add("trainer-${node.depth.coerceIn(1, 7)}")
                    addAll(node.roster.map { it.name })
                }
                addAll(CreatureId.entries.map { it.name })
                addAll(SceneCatalog.stages.map { it.id })
                addAll((1..7).map { "trainer-$it" })
            }.distinct()
            Log.println(Log.INFO, "FangkemengPreload", "begin assets=${keys.size} launchMs=$began")
            try {
                for (key in keys) {
                    ensureActive()
                    SpatialVoxelArt.preloadAsset(key)
                }
                complete = true
                Log.println(Log.INFO, "FangkemengPreload",
                    "ready assets=${keys.size} ms=${StartupClock.elapsed() - began} launchMs=${StartupClock.elapsed()}")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                failed = true
                Log.println(Log.ERROR, "FangkemengPreload", "failed ${Log.getStackTraceString(error)}")
            }
        }
    }

    /** 首页隐藏后没有新帧额度；前台加入同一任务时唤醒等待，避免进入 Stage 后互等。 */
    suspend fun awaitSubmission(promoted: Deferred<Unit>) {
        if (promoted.isCompleted) return
        select<Unit> {
            promoted.onAwait {}
            frames.onReceive {}
        }
    }

    fun pauseHome() {
        while (frames.tryReceive().isSuccess) { /* 隐藏期间不消费旧帧额度。 */ }
        lastFrame = 0L
        windowStarted = 0L
        frameCount = 0
        maxGapMs = 0
    }

    fun releaseHome(owner: Any) {
        homes.remove(owner)
        if (homes.isNotEmpty()) return
        pauseHome()
        job?.cancel()
        job = null
        failed = false
        SpatialVoxelArt.cancelBackgroundLoads()
    }
}
