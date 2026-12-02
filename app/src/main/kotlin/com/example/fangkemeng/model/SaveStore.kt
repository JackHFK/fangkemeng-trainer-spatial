package com.example.fangkemeng.model

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 永久进度 + 本轮 roguelike 状态的本地存档（SharedPreferences 字符串 KV）。 */
data class PlayerProfile(
    val party: MutableList<CreatureId> = DemoData.defaultParty.toMutableList(),
    val loadouts: MutableMap<CreatureId, List<String>> = mutableMapOf(),
    val unlocked: MutableSet<CreatureId> = DemoData.starters.toMutableSet(),
    val levels: MutableMap<CreatureId, Int> = DemoData.starters.associateWith { 10 }.toMutableMap(),
    val exp: MutableMap<CreatureId, Int> = DemoData.starters.associateWith { 0 }.toMutableMap(),
    var bestLayer: Int = 0,
    var runsCleared: Int = 0,
    var totalWins: Int = 0,
    /** 永久金币钱包，开新一轮不重置。 */
    var gold: Int = START_GOLD,
    var run: RunState = RunState(),
    /** 补给/商店获得的道具库存（跨战斗，本轮有效）。 */
    var potions: Int = 0,
    var revives: Int = 0,
) {
    fun levelOf(id: CreatureId): Int = levels[id] ?: 10
    val battleSquad: RunSquad get() = run.squad ?: RunSquad.freeze(this)

    val recruitmentLevel: Int
        get() = unlocked.map(::levelOf).sortedDescending().take(3).lastOrNull() ?: CreatureGrowth.BASE_LEVEL

    /** 在解锁前取第三高等级；招募不替玩家更改编队。 */
    fun acquirePartner(id: CreatureId): Boolean {
        if (isUnlocked(id)) return false
        levels[id] = recruitmentLevel
        unlocked += id
        return true
    }

    fun loadoutOf(id: CreatureId): List<Move> =
        DemoData.loadoutFor(id, loadouts[id] ?: emptyList())

    /** 整份草稿先验证再提交，拒绝部分写入和静默补默认招式。 */
    fun commitPreparation(newParty: List<CreatureId>, newLoadouts: Map<CreatureId, List<String>>): Boolean {
        if (run.active) return CampaignFlow.editLineup(this, newParty, newLoadouts)
        val acceptedParty = newParty.toList()
        val acceptedLoadouts = newLoadouts.mapValues { it.value.toList() }
        if (PreparationDraft.validationIssue(this, acceptedParty, acceptedLoadouts) != null) return false
        party.clear()
        party.addAll(acceptedParty)
        loadouts.putAll(acceptedLoadouts)
        return true
    }

    fun isUnlocked(id: CreatureId): Boolean = id in unlocked

    /** 新一轮保留金币、伙伴、等级和配招，清空本轮道具与遗物。 */
    fun startNewRun() {
        if (run.active) return
        run = RunState()
        potions = 0
        revives = 0
    }

    companion object { const val START_GOLD = 80 }
}

sealed interface SaveEntry {
    data object Empty : SaveEntry
    data class Existing(val profile: PlayerProfile, val needsMigration: Boolean) : SaveEntry
    data object Unreadable : SaveEntry
}

/** 进程内共享的玩家状态：首页与 Stage 共用同一份。 */
object PlayerState {
    var revision by mutableStateOf(0)
        private set
    var entry by mutableStateOf<SaveEntry>(SaveEntry.Empty)
        private set
    var profile = PlayerProfile()

    @Synchronized
    fun reload() {
        entry = SaveStore.probe()
        profile = (entry as? SaveEntry.Existing)?.profile ?: PlayerProfile()
        revision++
    }

    /** 只在玩家点选入口时迁移旧档或建立新档；重新探测以免覆盖变化过的存档。 */
    @Synchronized
    fun enter(create: Boolean): Boolean {
        val latest = SaveStore.probe()
        entry = latest
        val loaded = when (latest) {
            SaveEntry.Empty -> if (create) PlayerProfile() else return false
            is SaveEntry.Existing -> if (!create) latest.profile else return false
            SaveEntry.Unreadable -> return false
        }
        if (latest !is SaveEntry.Existing || latest.needsMigration) {
            if (!SaveStore.save(loaded)) return false
        }
        publish(loaded)
        return true
    }

    @Synchronized
    internal fun startChallenge(replacing: String? = null): Boolean {
        val next = when (val latest = SaveStore.probe()) {
            SaveEntry.Empty -> if (replacing == null) PlayerProfile() else return false
            is SaveEntry.Existing -> latest.profile
            SaveEntry.Unreadable -> return false
        }
        if (next.run.active) {
            val offer = CampaignFlow.quoteRetreat(next.run) ?: return false
            if (offer.runId != replacing || !CampaignFlow.abandonRun(next, offer)) return false
        } else if (replacing != null) return false
        if (next.run.completed) next.startNewRun()
        if (!CampaignFlow.beginRun(next) || !SaveStore.save(next)) return false
        publish(next)
        return true
    }

    @Synchronized
    fun persist(): Boolean {
        if (entry == SaveEntry.Unreadable || !SaveStore.save(profile)) return false
        publish(profile)
        return true
    }

    /** 先持久化整份候选，再发布；失败时调用方仍持有旧档。 */
    @Synchronized
    fun transact(change: (PlayerProfile) -> Boolean): Boolean {
        if (entry !is SaveEntry.Existing) return false
        val candidate = profile.copy(
            party = profile.party.toMutableList(),
            loadouts = profile.loadouts.toMutableMap(),
            unlocked = profile.unlocked.toMutableSet(),
            levels = profile.levels.toMutableMap(),
            exp = profile.exp.toMutableMap(),
        )
        if (!change(candidate) || !SaveStore.save(candidate)) return false
        publish(candidate)
        return true
    }

    private fun publish(loaded: PlayerProfile) {
        profile = loaded
        entry = SaveEntry.Existing(loaded, needsMigration = false)
        revision++
    }
}

object SaveStore {
    private const val FILE = "fangkemeng.save"
    private const val SCHEMA = 4
    private var prefs: SharedPreferences? = null
    private var backingFiles: List<java.io.File> = emptyList()

    fun init(
        context: Context,
        slot: String = FILE,
        decorate: (SharedPreferences) -> SharedPreferences = { it },
    ) {
        val app = context.applicationContext
        backingFiles = listOf(slot + ".xml", slot + ".xml.bak").map {
            java.io.File(app.applicationInfo.dataDir, "shared_prefs/$it")
        }
        prefs = decorate(app.getSharedPreferences(slot, Context.MODE_PRIVATE))
    }

    /** Android 可能将损坏的 XML 读成空映射；已有文件时保护这个档。 */
    fun probe(): SaveEntry {
        val p = prefs ?: return SaveEntry.Unreadable
        return try {
            when {
                p.all.isEmpty() -> if (backingFiles.any { it.exists() }) SaveEntry.Unreadable else SaveEntry.Empty
                else -> {
                    val schema = p.getInt("runSchema", 0)
                    require(schema in setOf(0, 2, 3, SCHEMA))
                    SaveEntry.Existing(decode(p), needsMigration = schema != SCHEMA)
                }
            }
        } catch (_: Exception) {
            SaveEntry.Unreadable
        }
    }

    /** 保留显式加载并迁移的调用；标题只通过 probe 检查，不触发写入。 */
    fun load(): PlayerProfile {
        return when (val entry = probe()) {
            SaveEntry.Empty -> PlayerProfile()
            SaveEntry.Unreadable -> error("无法读取玩家存档")
            is SaveEntry.Existing -> entry.profile.also {
                if (entry.needsMigration) check(save(it))
            }
        }
    }

    private fun decode(p: SharedPreferences): PlayerProfile {
        val profile = PlayerProfile(
            party = readCreatureList(p, "party", DemoData.defaultParty).toMutableList(),
            unlocked = readCreatureList(p, "unlocked", DemoData.starters).toMutableSet(),
            potions = p.getInt("potions", 0),
            revives = p.getInt("revives", 0),
            bestLayer = p.getInt("bestLayer", 0),
            runsCleared = p.getInt("runsCleared", 0),
            totalWins = p.getInt("totalWins", 0),
            gold = p.getInt("walletGold", p.getInt("runGold", PlayerProfile.START_GOLD)).coerceAtLeast(0),
        )
        // 配招
        p.getString("loadouts", null)?.split(';')?.forEach { entry ->
            val parts = entry.split(':')
            if (parts.size == 2) {
                val id = DemoData.availableSpecies().firstOrNull {
                    it.creatureId.name.equals(parts[0], ignoreCase = true)
                }?.creatureId
                if (id != null) profile.loadouts[id] = parts[1].split(',').filter { it.isNotBlank() }
            }
        }
        // 等级 / 经验
        p.getString("levels", null)?.split(';')?.forEach { entry ->
            val parts = entry.split(':')
            if (parts.size == 2) {
                DemoData.availableSpecies().firstOrNull {
                    it.creatureId.name.equals(parts[0], ignoreCase = true)
                }?.let { profile.levels[it.creatureId] = parts[1].toIntOrNull() ?: 10 }
            }
        }
        p.getString("exp", null)?.split(';')?.forEach { entry ->
            val parts = entry.split(':')
            if (parts.size == 2) {
                DemoData.availableSpecies().firstOrNull {
                    it.creatureId.name.equals(parts[0], ignoreCase = true)
                }?.let { profile.exp[it.creatureId] = parts[1].toIntOrNull() ?: 0 }
            }
        }
        val schema = p.getInt("runSchema", 0)
        profile.run = if (schema in 2..SCHEMA) RunCodec.decode(requireNotNull(p.getString("runState", null)))
            else RunCodec.migrateLegacy(profile, p.getString("runId", null), p.getInt("runLayer", 1),
                p.getString("runRelics", "").orEmpty().split(',').filter { it.isNotBlank() },
                p.getInt("pendingRewardNode", 0).takeIf { it > 0 }, p.getString("rewardRelic", null))
        if (schema == 2) profile.run = RunCodec.migrateBranchRoutes(profile.run)
        profile.run = profile.run.withLegacySquad(profile)
        return profile
    }

    fun save(profile: PlayerProfile): Boolean {
        val p = prefs ?: return false
        val before = p.all
        val edit = p.edit().apply {
            putString("party", profile.party.joinToString(",") { it.name.lowercase() })
            putString("unlocked", profile.unlocked.joinToString(",") { it.name.lowercase() })
            putString(
                "loadouts",
                profile.loadouts.entries.joinToString(";") { (id, names) ->
                    "${id.name.lowercase()}:${names.joinToString(",")}"
                },
            )
            putString(
                "levels",
                profile.levels.entries.joinToString(";") { (id, lv) -> "${id.name.lowercase()}:$lv" },
            )
            putString(
                "exp",
                profile.exp.entries.joinToString(";") { (id, e) -> "${id.name.lowercase()}:$e" },
            )
            putInt("potions", profile.potions)
            putInt("revives", profile.revives)
            putInt("bestLayer", profile.bestLayer)
            putInt("runsCleared", profile.runsCleared)
            putInt("totalWins", profile.totalWins)
            putInt("walletGold", profile.gold)
            remove("runGold")
            putInt("runSchema", SCHEMA)
            putString("runState", RunCodec.encode(profile.run.withLegacySquad(profile)))
            listOf("runActive", "runLayer", "runRelics", "runId", "pendingRewardNode", "rewardRelic").forEach(::remove)
        }
        if (edit.commit()) return true
        // commit 先改进程内映射。失败时复原它，不能在本进程读到未确认的新档。
        if (p.all != before) p.edit().clear().apply {
            for ((key, value) in before) when (value) {
                is String -> putString(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is Boolean -> putBoolean(key, value)
                is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }.commit()
        return false
    }

    private fun readCreatureList(
        p: SharedPreferences,
        key: String,
        fallback: List<CreatureId>,
    ): List<CreatureId> {
        val raw = p.getString(key, null) ?: return fallback
        val ids = raw.split(',')
            .filter { it.isNotBlank() }
            .mapNotNull { name -> CreatureId.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
        return ids
    }
}
