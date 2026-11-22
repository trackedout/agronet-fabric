package org.trackedout.cards

import kotlinx.serialization.json.Json
import org.trackedout.CatalogFixture
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

/**
 * Proves the Kotlin card plans do what the committed Brilliance functions do, by parsing
 * every generated card function under cards/ and comparing it to [CardPlans].
 */
class CardParityTest {
    private val catalog = CatalogFixture.load().cardCatalog

    private fun committedSlugs(family: CardFamily) = BrillianceFunctions.listSlugs("cards/${family.dir}")

    @Test
    fun `every committed card function has a Kotlin plan and vice versa`() {
        CardFamily.entries.forEach { family ->
            assertEquals(
                committedSlugs(family).sorted(),
                CardPlans.slugs(family).sorted(),
                "Functions in cards/${family.dir} differ from the Kotlin plan list",
            )
        }
    }

    @Test
    fun `every planned card exists in the card data`() {
        CardFamily.entries.forEach { family ->
            CardPlans.slugs(family).forEach { slug ->
                assertTrue(CardPlans.plan(family, slug, catalog) != null, "No plan for ${family.dir}/$slug")
            }
        }
    }

    @Test
    fun `unknown cards have no plan`() {
        assertEquals(null, CardPlans.plan(CardFamily.BUY, "not_a_card", catalog))
        assertEquals(null, CardPlans.plan(CardFamily.PLAY, "1_tome", catalog))
    }

    @TestFactory
    fun `scoreboard, function and dispatch steps match the committed functions`(): List<DynamicTest> =
        forEveryFunction { family, slug ->
            val committed = BrillianceFunctions.parse("cards/${family.dir}/$slug")
            val planned = CardPlans.plan(family, slug, catalog)!!.lowered()

            assertEquals(emptyList<String>(), committed.unsupportedLines, "Unsupported lines in ${family.dir}/$slug")
            assertEquals(withoutLogText(committed.ops), withoutLogText(planned))
        }

    @TestFactory
    fun `log tellraw text matches the committed functions byte for byte`(): List<DynamicTest> =
        forEveryFunction { family, slug ->
            val committedLog = BrillianceFunctions.parse("cards/${family.dir}/$slug").ops.filterIsInstance<CardOp.Log>().single()
            val plannedLog = CardPlans.plan(family, slug, catalog)!!.filterIsInstance<CardOp.Log>().single()

            assertEquals(committedLog.tellrawJson, plannedLog.tellrawJson)
        }

    @TestFactory
    fun `log tellraw structure matches the committed functions`(): List<DynamicTest> =
        forEveryFunction { family, slug ->
            val committedLog = BrillianceFunctions.parse("cards/${family.dir}/$slug").ops.filterIsInstance<CardOp.Log>().single()
            val plannedLog = CardPlans.plan(family, slug, catalog)!!.filterIsInstance<CardOp.Log>().single()

            assertEquals(Json.parseToJsonElement(committedLog.tellrawJson), Json.parseToJsonElement(plannedLog.tellrawJson))
        }

    @TestFactory
    fun `dispatch tables match the Kotlin tables`(): List<DynamicTest> =
        AgronetFamily.entries.map { family ->
            DynamicTest.dynamicTest(family.objective) {
                assertEquals(parseDispatchTable(family).toSortedMap(), CardDispatch.entries(family).toSortedMap())
            }
        }

    @TestFactory
    fun `dispatch ids in per-card functions resolve to the same card`(): List<DynamicTest> =
        forEveryFunction { family, slug ->
            if (slug in CardPlans.TOME_BUNDLES.map { it.slug }) return@forEveryFunction
            val dispatch = BrillianceFunctions.parse("cards/${family.dir}/$slug").ops
                .filterIsInstance<CardOp.ScoreChange>()
                .single { it.objective.startsWith("do2.agronet.") }
            val agronetFamily = AgronetFamily.entries.single { it.scoreObjective == dispatch.objective }
            val action = parseDispatchTable(agronetFamily).getValue(dispatch.value)

            assertEquals(AgronetAction(agronetFamily.handler, slug.replace('_', '-')), action)
        }

    @TestFactory
    fun `tome functions dispatch to the matching add-item entry`(): List<DynamicTest> =
        CardPlans.TOME_BUNDLES.map { tome ->
            DynamicTest.dynamicTest(tome.slug) {
                val action = parseDispatchTable(AgronetFamily.BOUGHT).getValue(tome.dispatchId)
                assertEquals(AgronetAction("add-item", "victory-tome", tome.count), action)
            }
        }

    private fun forEveryFunction(check: (CardFamily, String) -> Unit): List<DynamicTest> =
        CardFamily.entries.flatMap { family ->
            CardPlans.slugs(family).map { slug ->
                DynamicTest.dynamicTest("${family.dir}/$slug") { check(family, slug) }
            }
        }

    // Log text is compared by its own tests so formatting differences are reported separately
    private fun withoutLogText(ops: List<CardOp>) =
        ops.map { if (it is CardOp.Log) it.copy(tellrawJson = "") else it }

    private fun parseDispatchTable(family: AgronetFamily): Map<Int, AgronetAction> {
        val line = Regex("""^execute if score \${'$'}dungeon ${Regex.escape(family.scoreObjective)} matches (-?\d+) run (\S+) (\S+)(?: (\d+))?$""")
        return BrillianceFunctions.file("external/agronet/${family.objective}").readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .associate { text ->
                val match = line.matchEntire(text) ?: error("Unparseable dispatch line: $text")
                val (id, handler, argument, count) = match.destructured
                val action = if (handler == "add-item") AgronetAction(handler, argument, count.toInt()) else AgronetAction(handler, argument)
                id.toInt() to action
            }
    }
}
