package com.example.fangkemeng.model

/** Frozen roster and levels with a run-local lineup. / 名册和等级冻结，出战队伍与招式在本局独立调整。 */
data class RunSquad(
    val levels: Map<CreatureId, Int>,
    val party: List<CreatureId>,
    val loadouts: Map<CreatureId, List<String>>,
) {
    fun levelOf(id: CreatureId): Int = levels.getValue(id)
    fun movesOf(id: CreatureId): List<String> = DemoData.loadoutFor(id, loadouts[id].orEmpty()).map(Move::name)

    companion object {
        fun freeze(profile: PlayerProfile) = RunSquad(
            profile.unlocked.associateWith(profile::levelOf),
            profile.party.toList(),
            profile.unlocked.associateWith { profile.loadoutOf(it).map(Move::name) },
        )
    }
}

/** Fill the run snapshot of an old save without replacing its battle or progression. / 补齐旧档快照，沿用原战斗。 */
internal fun RunState.withLegacySquad(profile: PlayerProfile): RunState {
    if (!active || squad != null) return this
    val frozen = RunSquad.freeze(profile)
    return copy(squad = frozen, hp = frozen.levels.mapValues { (id, level) ->
        hp[id] ?: CreatureGrowth.maxHp(level)
    } + frozen.party.zip(battle?.player.orEmpty().map(MonBattleState::hp)))
}
