package com.example.fangkemeng.model

/** 离开编辑器前只改草稿；玩家显式取消招式后才腾出名额。 */
class PreparationDraft(private var profile: PlayerProfile) {
    private val initialSquad = profile.battleSquad
    val party = initialSquad.party.toMutableList()
    val loadouts = initialSquad.levels.keys.associateWith(initialSquad::movesOf).toMutableMap()
    var lead: CreatureId? = party.firstOrNull()
        private set

    fun selectLead(id: CreatureId) {
        if (id in party) lead = id
    }

    fun orderedParty(): List<CreatureId> = listOfNotNull(lead) + party.filter { it != lead }

    fun refreshRoster(latest: PlayerProfile) {
        profile = latest
        val squad = latest.battleSquad
        for (id in squad.levels.keys) loadouts.putIfAbsent(id, squad.movesOf(id))
    }

    fun moves(id: CreatureId): List<String> = loadouts[id].orEmpty()

    /** 比较实际会写入的首发、队伍及配招，浏览与独立的成长操作不算改队。 */
    val hasChanges: Boolean get() = profile.battleSquad.let { squad ->
        orderedParty() != squad.party || loadouts.any { (id, names) -> names != squad.movesOf(id) }
    }

    fun toggleMove(id: CreatureId, name: String): Boolean {
        if (id !in profile.battleSquad.levels || DemoData.movesFor(id).none { it.name == name }) return false
        val current = moves(id)
        loadouts[id] = when {
            name in current -> current - name
            current.size < MOVE_COUNT -> current + name
            else -> return false
        }
        return true
    }

    fun togglePartner(id: CreatureId): Boolean {
        if (id !in profile.battleSquad.levels) return false
        when {
            id in party && party.size > 1 -> {
                party.remove(id)
                if (id == lead) lead = null
            }
            id !in party && party.size < 3 -> party.add(id)
            else -> return false
        }
        return true
    }

    val issue: String? get() = validationIssue(profile.battleSquad, party, loadouts)
        ?: (if (lead !in party) "请选择首发伙伴" else null)
        ?: if (profile.run.active && party.none { id ->
                val run = profile.run
                val i = profile.battleSquad.party.indexOf(id)
                (run.battle?.player?.getOrNull(i)?.hp ?: run.hp[id] ?: 0) > 0
            }) "至少保留一位可出战伙伴" else null

    companion object {
        const val MOVE_COUNT = 3

        fun validMoves(id: CreatureId, names: List<String>): Boolean =
            names.size == MOVE_COUNT && names.distinct().size == MOVE_COUNT &&
                names.all { name -> DemoData.movesFor(id).any { it.name == name } }

        fun validationIssue(profile: PlayerProfile, party: List<CreatureId>, loadouts: Map<CreatureId, List<String>>): String? {
            return validationIssue(RunSquad.freeze(profile), party, loadouts)
        }

        internal fun validationIssue(squad: RunSquad, party: List<CreatureId>, loadouts: Map<CreatureId, List<String>>): String? {
            if (party.size !in 1..3 || party.distinct().size != party.size || party.any { it !in squad.levels })
                return "请选择 1–3 位伙伴"
            val invalid = (party + loadouts.keys).distinct().firstOrNull { id ->
                id !in squad.levels || !validMoves(id, loadouts[id] ?: squad.movesOf(id))
            }
            return invalid?.let { "${DemoData.speciesOf(it.name)?.name ?: it.name}：需选满 3 招" }
        }
    }
}
