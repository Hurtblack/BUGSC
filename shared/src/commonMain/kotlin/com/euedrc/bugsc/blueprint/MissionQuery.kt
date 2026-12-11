package com.euedrc.bugsc.blueprint

/** Query rules also accept lightweight Android Room summaries with prebuilt search tokens. */
object MissionQuery {
    fun systems(missions: List<RewardMission>): List<String> = missions.flatMap { it.availableSystems }
        .filter(String::isNotBlank).distinct().sorted()

    fun factions(missions: List<RewardMission>): List<String> = missions.mapNotNull { it.displayFaction }
        .filter(String::isNotBlank).distinct().sorted()

    fun byReward(missions: List<RewardMission>): List<RewardMission> = missions.sortedByDescending { it.rewardUec }

    fun search(
        missions: List<RewardMission>, query: String = "", selectedSystem: String = "__all__",
        selectedFaction: String = "__all__", specialFilter: MissionSpecialFilter = MissionSpecialFilter.ALL,
    ): List<RewardMission> = byReward(missions.filter { it.matchesMissionQuery(query, selectedSystem, selectedFaction, specialFilter) })
}
