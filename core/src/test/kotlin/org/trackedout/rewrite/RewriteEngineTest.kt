package org.trackedout.rewrite

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.trackedout.CatalogFixture
import java.io.File

class RewriteEngineTest {
    private val rules = listOf(RewriteRule("do2:cards/play/sneak", "do2-card play sneak", "cards.play"))
    private val engine = RewriteEngine(CommandRewriter(rules))

    private fun block(
        command: String,
        x: Int = 0,
        conditional: Boolean = false,
        chain: ChainPosition = ChainPosition.NONE,
    ) = BlockInfo("minecraft:overworld", x, 10, 0, "command_block", conditional, false, chain, command)

    private fun report(blocks: List<BlockInfo>, applied: Boolean): Pair<List<ReportEntry>, ReportSummary> {
        val entries = engine.entries(engine.plan(blocks), applied)
        return entries to engine.summary(blocks.size, entries)
    }

    @Test
    fun `dry run reports would-rewrite and counts nothing as rewritten`() {
        val (entries, summary) = report(listOf(block("function do2:cards/play/sneak")), applied = false)

        assertEquals(ReportStatus.WOULD_REWRITE, entries.single().status)
        assertEquals(0, summary.rewritten)
        assertEquals(1, summary.wouldRewrite)
    }

    @Test
    fun `apply reports rewritten blocks with old and new command`() {
        val (entries, summary) = report(listOf(block("function do2:cards/play/sneak")), applied = true)

        val entry = entries.single()
        assertEquals("function do2:cards/play/sneak", entry.oldCommand)
        assertEquals("do2-card play sneak", entry.newCommand)
        assertEquals("cards.play", entry.rule)
        assertEquals(1, summary.rewritten)
    }

    @Test
    fun `summary counts scanned, matched, skipped and unmatched card calls`() {
        val blocks = listOf(
            block("function do2:cards/play/sneak"),
            block("schedule function do2:cards/play/sneak 1t"),
            block("function do2:cards/play/unknown"),
            block("say hello"),
        )
        val (_, summary) = report(blocks, applied = false)

        assertEquals(4, summary.scanned)
        assertEquals(2, summary.matched)
        assertEquals(mapOf(CommandRewriter.REASON_SCHEDULE to 1), summary.skipped)
        assertEquals(1, summary.unmatchedCardCalls)
    }

    @Test
    fun `chain and conditional rewrites are flagged`() {
        val blocks = listOf(
            block("function do2:cards/play/sneak", x = 1, conditional = true),
            block("function do2:cards/play/sneak", x = 2, chain = ChainPosition.MEMBER),
            block("function do2:cards/play/sneak", x = 3),
        )
        val (entries, summary) = report(blocks, applied = false)

        assertEquals(listOf("conditional"), entries[0].flags)
        assertEquals(listOf("chain-member"), entries[1].flags)
        assertEquals(emptyList<String>(), entries[2].flags)
        assertEquals(2, summary.flaggedChainOrConditional)
    }

    @Test
    fun `untouched blocks do not appear in the report`() {
        val (entries, _) = report(listOf(block("say hello")), applied = false)

        assertEquals(emptyList<ReportEntry>(), entries)
    }

    @Test
    fun `report lines never end with a period`() {
        val (entries, _) = report(
            listOf(block("function do2:cards/play/sneak"), block("schedule function do2:cards/play/sneak 1t"), block("function do2:cards/x/y")),
            applied = false,
        )

        entries.forEach { assertFalse(it.describe().endsWith("."), it.describe()) }
    }

    @Test
    fun `undo restores only when the block still holds the rewritten command`() {
        val entry = ReportEntry(
            "minecraft:overworld", 0, 10, 0, "command_block", false, false, "none",
            oldCommand = "function a", newCommand = "do2-card play sneak", status = ReportStatus.REWRITTEN,
        )

        assertEquals(UndoDecision.Restore("function a"), UndoPlanner.decide(entry, "do2-card play sneak"))
        assertEquals(UndoDecision.Skip("command changed since the rewrite"), UndoPlanner.decide(entry, "something else"))
        assertEquals(UndoDecision.Skip("block not found"), UndoPlanner.decide(entry, null))
    }

    @Test
    fun `undo ignores entries that were never rewritten`() {
        val entry = ReportEntry(
            "minecraft:overworld", 0, 10, 0, "command_block", false, false, "none",
            oldCommand = "function a", status = ReportStatus.WOULD_REWRITE,
        )

        assertNull(UndoPlanner.decide(entry, "function a"))
    }

    @Test
    fun `apply and undo are only allowed on builders and sandbox servers`() {
        listOf("builders", "builders2", "s400", "s409").forEach { assertTrue(RewriteSafety.isApplyAllowed(it), it) }
        listOf("d800", "d701", "lobby", "velocity", "unknown", "builders-x", "s40").forEach { assertFalse(RewriteSafety.isApplyAllowed(it), it) }
    }

    @Test
    fun `card fixes are allowed on builders, sandboxes and dungeons`() {
        listOf("builders", "builders2", "s400", "d800", "d701").forEach { assertTrue(RewriteSafety.isCardFixAllowed(it), it) }
        listOf("lobby", "velocity", "unknown", "builders-x", "s40", "d80").forEach { assertFalse(RewriteSafety.isCardFixAllowed(it), it) }
    }

    @Test
    fun `options parse the box and flags`() {
        val options = RewriteOptions.parse("box=1,2,3,-4,-5,-6 minecarts inventory=a/b.json rules=r.json")

        assertEquals(BoxBounds(1, 2, 3, -4, -5, -6), options.box)
        assertTrue(options.includeMinecarts)
        assertEquals("a/b.json", options.inventoryPath)
        assertEquals("r.json", options.rulesPath)
    }

    @Test
    fun `options parse the league`() {
        assertEquals("do2-s2-comp", RewriteOptions.parse("league=do2-s2-comp").league)
    }

    @Test
    fun `options default to the dungeon box`() {
        assertEquals(RewriteOptions(), RewriteOptions.parse(null))
        assertEquals(BoxBounds.DUNGEON, RewriteOptions.parse("  ").box)
    }

    @Test
    fun `options reject unknown tokens and bad boxes`() {
        listOf("nonsense", "box=1,2,3", "box=a,b,c,d,e,f").forEach { text ->
            val failure = runCatching { RewriteOptions.parse(text) }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException, text)
        }
    }

    @Test
    fun `inventory comparison finds missing, extra and differing blocks`() {
        val inventory = listOf(
            InventoryEntry(listOf(0, 10, 0), command = "function a"),
            InventoryEntry(listOf(1, 10, 0), command = "function b"),
            InventoryEntry(listOf(2, 10, 0), command = "/function c"),
            InventoryEntry(listOf(500, 10, 0), command = "function outside"),
        )
        val scanned = listOf(
            block("function a", x = 0),
            block("function changed", x = 2),
            block("function extra", x = 3),
        )

        val result = InventoryComparison.compare("inv", inventory, scanned, BoxBounds(-10, 0, -10, 10, 20, 10))

        assertEquals(listOf(BlockPosition(1, 10, 0)), result.inventoryNotFoundInWorld)
        assertEquals(listOf(BlockPosition(3, 10, 0)), result.foundButNotInInventory)
        assertEquals(listOf(InventoryMismatch(2, 10, 0, "/function c", "function changed")), result.commandDiffers)
        assertEquals(1, result.inventoryBlocksOutsideBox)
    }

    @Test
    fun `rules round trip through json`() {
        val encoded = RuleJson.encode(rules)

        assertEquals(rules, RuleJson.decode(encoded))
        assertEquals(rules, JsonRuleSource(encoded, "test").rules())
    }

    @Test
    fun `card rules cover exactly the card functions and every rule names a real function`() {
        val catalog = CatalogFixture.load().cardCatalog
        val cardRules = CardRuleSource(catalog).rules()
        val functionsRoot = File(System.getProperty("brilliance.functions"))

        cardRules.forEach { rule ->
            val path = rule.function.removePrefix("do2:") + ".mcfunction"
            assertTrue(File(functionsRoot, path).isFile, "Missing function for ${rule.function}")
        }
        assertEquals(cardRules.size, cardRules.map { it.function }.toSet().size)
        assertEquals(
            setOf("cards.buy", "cards.play", "cards.available"),
            cardRules.map { it.rule }.toSet(),
        )
    }

    @Test
    fun `dry run over the real command block inventory is idempotent and finds card calls`() {
        val inventoryDir = File(System.getProperty("brilliance.command_blocks"))
        val commands = InventoryComparison.load(inventoryDir).map { it.command }
        val cardRewriter = CommandRewriter(CardRuleSource(CatalogFixture.load().cardCatalog).rules())

        val outcomes = commands.map { it to cardRewriter.rewrite(it) }
        val rewrites = outcomes.mapNotNull { (_, outcome) -> (outcome as? RewriteOutcome.Rewrite)?.newCommand }

        assertTrue(rewrites.size > 50, "Expected card calls in the inventory, found ${rewrites.size}")
        rewrites.forEach { assertEquals(RewriteOutcome.NoMatch, cardRewriter.rewrite(it), "Not idempotent: $it") }
    }
}
