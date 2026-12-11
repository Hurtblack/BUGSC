package com.euedrc.bugsc.shipfit

object ShipSearchResolver {
    private val whitespace = Regex("""\s+""")
    private val punctuation = Regex("""[，。？！?！、,.;；:：()\[\]{}"'“”‘’/\\_-]""")
    private val commonShipAliases = mapOf(
        "railen" to listOf("锐伦", "锐轮", "瑞伦"),
        "syulen" to listOf("速伦", "速轮", "絮伦"),
        "tiburon" to listOf("提布龙", "提伯龙", "泰伯伦", "鲨鱼"),
    )
    private val manufacturerPrefixes = listOf(
        "RSI",
        "Roberts Space Industries",
        "Aegis",
        "Aegis Dynamics",
        "Anvil",
        "Drake",
        "MISC",
        "Origin",
        "Crusader",
        "Argo",
        "Mirai",
        "Esperia",
        "Gatac",
        "Aopoa",
        "Kruger",
        "Consolidated Outland",
        "C.O.",
        "Banu",
        "Vanduul",
        "Tumbril",
        "Greycat",
    )

    fun resolve(input: String, ships: List<ShipCard>): ShipCard? {
        val query = normalize(input)
        if (query.isBlank()) return null
        return ships.firstOrNull { ship ->
            candidates(ship).any { normalize(it) == query }
        } ?: ships.firstOrNull { ship ->
            candidates(ship).any { candidate ->
                val normalized = normalize(candidate)
                normalized.isNotBlank() && (normalized.contains(query) || query.contains(normalized))
            }
        }
    }

    /** Prepared once per loaded summary catalog, never per keystroke. */
    class Index internal constructor(private val entries: List<Pair<ShipCard, List<String>>>) {
        fun search(input: String): List<ShipCard> {
            val query = normalize(input)
            if (query.isBlank()) return entries.map { it.first }
            val exact = mutableListOf<ShipCard>()
            val partial = mutableListOf<ShipCard>()
            for ((ship, candidates) in entries) {
                if (candidates.any { it == query }) exact += ship
                else if (candidates.any { it.isNotBlank() && (it.contains(query) || query.contains(it)) }) partial += ship
            }
            return exact + partial
        }
    }

    fun index(ships: List<ShipCard>): Index = Index(ships.map { ship -> ship to candidates(ship).map(::normalize).distinct() })

    /** Same ship-page rules as Android, retaining every explicit candidate. */
    fun search(input: String, ships: List<ShipCard>): List<ShipCard> = index(ships).search(input)

    fun displayLabel(ship: ShipCard): String {
        val zh = ship.zhName
        return if (!zh.isNullOrBlank()) "$zh (${ship.name}) (${ship.id})" else "${ship.name} (${ship.id})"
    }

    private fun candidates(ship: ShipCard): List<String> = buildList {
        val aliases = commonAliases(ship)
        add(ship.id)
        add(ship.name)
        add(displayLabel(ship))
        ship.zhName?.takeIf { it.isNotBlank() }?.let(::add)
        aliases.forEach(::add)
        manufacturerPrefixes.forEach { prefix ->
            add("$prefix ${ship.name}")
            ship.zhName?.takeIf { it.isNotBlank() }?.let { add("$prefix $it") }
            aliases.forEach { add("$prefix $it") }
        }
    }

    private fun commonAliases(ship: ShipCard): List<String> {
        val haystack = normalize("${ship.id} ${ship.name}")
        return commonShipAliases
            .filterKeys { key -> haystack.contains(normalize(key)) }
            .values
            .flatten()
    }

    private fun normalize(value: String): String =
        value.lowercase()
            .replace(punctuation, " ")
            .replace(whitespace, " ")
            .trim()
}
