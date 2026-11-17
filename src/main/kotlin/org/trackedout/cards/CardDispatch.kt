package org.trackedout.cards

/** The three numeric dispatch tables in `do2:external/agronet/card_{played,bought,available}`. */
enum class AgronetFamily(val objective: String, val handler: String) {
    PLAYED("card_played", "card-played"),
    BOUGHT("card_bought", "card-bought"),
    AVAILABLE("card_available", "card-available");

    val scoreObjective: String
        get() = "do2.agronet.$objective"

    val dispatchFunction: String
        get() = "do2:external/agronet/$objective"
}

/** What a dispatch table entry runs: `card-played <slug>` or `add-item <item> <count>`. */
data class AgronetAction(val handler: String, val argument: String, val count: Int = 1)

/**
 * Port of the Brilliance `card_dispatch.py` tables. The card ids are positions in
 * these lists, so the order is the contract and the parity tests compare it to the
 * committed dispatch functions.
 */
object CardDispatch {
    private val COMMON_SLUGS = listOf(
        "moment_of_clarity", "sneak", "stability", "treasure_hunter", "ember_seeker",
        "evasion", "tread_lightly", "loot_and_scoot", "frost_focus", "second_wind",
        "beast_sense", "bounding_strides", "reckless_charge", "sprint", "nimble_looting",
        "smash_and_grab", "quickstep", "suit_up", "adrenaline_rush", "eerie_silence",
        "dungeon_repairs", "swagger", "chill_step", "speed_runner", "eyes_on_the_prize",
        "pirates_booty", "cold_snap", "silent_runner", "fuzzy_bunny_slippers", "deepfrost",
        "brilliance",
    )

    val LEGENDARIES = listOf("avalanche", "cash_cow", "glorious_moment", "boots_of_swiftness", "beast_master")

    /** Cards under the "Card Bought" section: bought with embers. */
    val SHOP_CARDS = COMMON_SLUGS

    private val GAINED_IN_DUNGEON = listOf("moment_of_clarity", "pork_chop_power", "pay_to_win", "tactical_approach")

    /** Dispatched by the card_available table but without a cards/available/<slug> function. */
    val AVAILABLE_WITHOUT_FUNCTION = setOf("pay_to_win", "tactical_approach", "pork_chop_power", "stumble")

    private val PLAYED = COMMON_SLUGS + listOf(
        "pay_to_win", "tactical_approach", "pork_chop_power", "stumble", "dungeon_lackey",
        "avalanche", "beast_master", "boots_of_swiftness", "cash_cow", "glorious_moment",
        "recon_key", "delve_key", "manipulation", "dungeon_maps",
    )

    private val AVAILABLE = COMMON_SLUGS + listOf("pay_to_win", "tactical_approach", "pork_chop_power", "stumble")

    // Items have explicit negative ids and do not consume a card index
    private val BOUGHT_ITEMS = mapOf(
        -1 to AgronetAction("add-item", "victory-tome", 1),
        -2 to AgronetAction("add-item", "victory-tome", 3),
        -3 to AgronetAction("add-item", "victory-tome", 5),
        -4 to AgronetAction("add-item", "shard-fragment", 1),
        -5 to AgronetAction("add-item", "copper-block", 1),
        -6 to AgronetAction("add-item", "exposed-copper", 1),
        -7 to AgronetAction("add-item", "weathered-copper", 1),
        -8 to AgronetAction("add-item", "oxidized-copper", 1),
        -10 to AgronetAction("add-item", "ice", 1),
        -11 to AgronetAction("add-item", "packed-ice", 1),
        -12 to AgronetAction("add-item", "blue-ice", 1),
        -14 to AgronetAction("add-item", "red-dye", 1),
    )

    private val BOUGHT = COMMON_SLUGS + GAINED_IN_DUNGEON + LEGENDARIES

    fun cards(family: AgronetFamily): List<String> = when (family) {
        AgronetFamily.PLAYED -> PLAYED
        AgronetFamily.BOUGHT -> BOUGHT
        AgronetFamily.AVAILABLE -> AVAILABLE
    }

    /** Dispatch id of a card: its position among the family's cards (first occurrence wins). */
    fun cardId(family: AgronetFamily, slug: String): Int =
        cards(family).indexOf(slug).also { require(it >= 0) { "$slug is not in the ${family.objective} table" } }

    fun action(family: AgronetFamily, id: Int): AgronetAction? {
        if (id < 0) {
            return if (family == AgronetFamily.BOUGHT) BOUGHT_ITEMS[id] else null
        }
        val slug = cards(family).getOrNull(id) ?: return null
        return AgronetAction(family.handler, slug.replace('_', '-'))
    }

    /** Every (id, action) the family's dispatch function should contain. */
    fun entries(family: AgronetFamily): Map<Int, AgronetAction> {
        val cardEntries = cards(family).indices.associateWith { action(family, it)!! }
        val itemEntries = if (family == AgronetFamily.BOUGHT) BOUGHT_ITEMS else emptyMap()
        return cardEntries + itemEntries
    }
}
