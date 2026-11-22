package org.trackedout.cards

import org.trackedout.cards.CardOp.AgronetDispatch
import org.trackedout.cards.CardOp.Log
import org.trackedout.cards.CardOp.RunFunctionAsHolder
import org.trackedout.cards.CardOp.ScoreAddFrom
import org.trackedout.cards.CardOp.ScoreChange
import org.trackedout.cards.ScoreMode.ADD
import org.trackedout.cards.ScoreMode.SET
import org.trackedout.cards.ScoreTarget.DUNGEON
import org.trackedout.cards.ScoreTarget.HOLDER

/** The `cards/<dir>/<slug>` function families that `do2-card <dir> <slug>` replaces. */
enum class CardFamily(val dir: String) {
    BUY("buy"),
    PLAY("play"),
    AVAILABLE("available");

    companion object {
        fun fromDir(dir: String): CardFamily? = entries.find { it.dir == dir }
    }
}

/** A Victory Tome bundle sold in the ember shop (`tome_buy.py`). */
data class TomeBundle(
    val slug: String,
    val verb: String,
    val count: Int,
    val shorthand: String,
    val dispatchId: Int,
)

/**
 * Builds the steps of every generated `do2:cards/{buy,play,available}/<slug>` function
 * from card data and the dispatch tables, mirroring the Brilliance generators.
 */
object CardPlans {
    val TOME_BUNDLES = listOf(
        TomeBundle("1_tome", "Tome Bought", 1, "1TM", -1),
        TomeBundle("3_tomes", "3 Tomes Bought", 3, "3TM", -2),
        TomeBundle("5_tomes", "5 Tomes Bought", 5, "5TM", -3),
    )

    private const val UNIQUE_CARD_COUNTING = "do2:cards/unique_card_counting"
    private val LIFETIME_SPENT_EMBERS = objective("lifetime", "spent", "embers")
    private val LIFETIME_ESCAPED_TOMES = objective("lifetime", "escaped", "tomes")

    /** Slugs that have a function in [family]. */
    fun slugs(family: CardFamily): List<String> = when (family) {
        CardFamily.BUY -> CardDispatch.SHOP_CARDS + CardDispatch.LEGENDARIES + TOME_BUNDLES.map { it.slug }
        CardFamily.PLAY -> CardDispatch.cards(AgronetFamily.PLAYED)
        CardFamily.AVAILABLE -> CardDispatch.cards(AgronetFamily.AVAILABLE) - CardDispatch.AVAILABLE_WITHOUT_FUNCTION
    }

    const val COMMAND_LITERAL = "do2-card"

    fun functionId(family: CardFamily, slug: String) = "do2:cards/${family.dir}/$slug"

    fun command(family: CardFamily, slug: String) = "$COMMAND_LITERAL ${family.dir} $slug"

    fun plan(family: CardFamily, slug: String, catalog: CardCatalog): List<CardOp>? {
        if (slug !in slugs(family)) {
            return null
        }
        val tome = TOME_BUNDLES.find { it.slug == slug }
        return when {
            family == CardFamily.BUY && tome != null -> tomePlan(tome)
            else -> catalog.find(slug)?.let { cardPlan(family, it) }
        }
    }

    private fun cardPlan(family: CardFamily, card: CatalogCard): List<CardOp> = when (family) {
        CardFamily.PLAY -> playPlan(card)
        CardFamily.BUY -> buyPlan(card)
        CardFamily.AVAILABLE -> availablePlan(card)
    }

    private fun playPlan(card: CatalogCard): List<CardOp> {
        val code = card.shorthand
        val runPlayed = objective("run", "cards", "played", code)
        val totalPlayed = objective("cards", "played", code)
        return listOf(
            log(CardLogText.LEVEL_PLAY, "Card Played", card),
            ScoreChange.of(ADD, HOLDER, runPlayed, 1),
            ScoreChange.of(ADD, HOLDER, totalPlayed, 1),
            ScoreChange.of(ADD, DUNGEON, runPlayed, 1),
            ScoreChange.of(ADD, DUNGEON, totalPlayed, 1),
            AgronetDispatch(AgronetFamily.PLAYED, CardDispatch.cardId(AgronetFamily.PLAYED, card.slug)),
        )
    }

    private fun availablePlan(card: CatalogCard): List<CardOp> {
        val code = card.shorthand
        val runAvailable = objective("run", "cards", "available", code)
        val totalAvailable = objective("cards", "available", code)
        return listOf(
            log(CardLogText.LEVEL_DEFAULT, "Card Available", card),
            ScoreChange.of(SET, HOLDER, runAvailable, 1),
            ScoreChange.of(ADD, HOLDER, totalAvailable, 1),
            ScoreChange.of(SET, DUNGEON, runAvailable, 1),
            ScoreChange.of(ADD, DUNGEON, totalAvailable, 1),
            AgronetDispatch(AgronetFamily.AVAILABLE, CardDispatch.cardId(AgronetFamily.AVAILABLE, card.slug)),
        )
    }

    // Legendaries are crafted in the dungeon rather than bought, so they cost no embers
    private fun buyPlan(card: CatalogCard): List<CardOp> {
        val code = card.shorthand
        val crafted = card.slug in CardDispatch.LEGENDARIES
        val totalBought = objective("cards", "bought", code)
        val runBought = objective("run", "cards", "bought", code)
        val verb = if (crafted) "Card Crafted" else "Card Bought"

        val ops = mutableListOf(
            log(CardLogText.LEVEL_DEFAULT, verb, card),
            ScoreChange.of(ADD, HOLDER, totalBought, 1),
            ScoreChange.of(SET, HOLDER, runBought, 1),
            ScoreChange.of(ADD, DUNGEON, totalBought, 1, asHolder = true),
            ScoreChange.of(SET, DUNGEON, runBought, 1, asHolder = true),
        )
        if (!crafted) {
            ops += chargeEmbers(code)
        }
        ops += RunFunctionAsHolder(UNIQUE_CARD_COUNTING)
        ops += AgronetDispatch(AgronetFamily.BOUGHT, CardDispatch.cardId(AgronetFamily.BOUGHT, card.slug))
        return ops
    }

    private fun tomePlan(tome: TomeBundle): List<CardOp> {
        val totalBought = objective("cards", "bought", tome.shorthand)
        val runBought = objective("run", "cards", "bought", tome.shorthand)
        val itemSnbt = Snbt.victoryTomeItem(tome.count)
        return listOf(
            Log(CardLogText.LEVEL_DEFAULT, CardLogText.tellraw(tome.verb, "§3${CardLogText.TOME_LABEL}", itemSnbt)),
            ScoreChange.of(ADD, HOLDER, LIFETIME_ESCAPED_TOMES, tome.count),
            ScoreChange.of(ADD, HOLDER, totalBought, 1),
            ScoreChange.of(SET, HOLDER, runBought, 1),
        ) + chargeEmbers(tome.shorthand) + listOf(
            RunFunctionAsHolder(UNIQUE_CARD_COUNTING),
            AgronetDispatch(AgronetFamily.BOUGHT, tome.dispatchId),
        )
    }

    private fun chargeEmbers(code: String): List<CardOp> {
        val price = objective("cards", "price", code)
        return listOf(
            ScoreAddFrom.of(HOLDER, LIFETIME_SPENT_EMBERS, DUNGEON, price),
            ScoreAddFrom.of(DUNGEON, LIFETIME_SPENT_EMBERS, DUNGEON, price),
        )
    }

    private fun log(level: Int, verb: String, card: CatalogCard) =
        Log(level, CardLogText.tellraw(verb, "§a${CardLogText.label(card)}", Snbt.cardItem(card)))

    private fun objective(vararg parts: String) = (listOf("do2") + parts).joinToString(".")
}
