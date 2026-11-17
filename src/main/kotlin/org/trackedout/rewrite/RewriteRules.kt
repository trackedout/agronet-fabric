package org.trackedout.rewrite

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.trackedout.cards.CardCatalog
import org.trackedout.cards.CardFamily
import org.trackedout.cards.CardPlans
import java.io.File

/** Replace calls to the function [function] with the command [command]; [rule] names the rule group for reports. */
@Serializable
data class RewriteRule(val function: String, val command: String, val rule: String)

/** Where rewrite rules come from: generated in code today, a JSON file (future content repo output) later. */
interface RewriteRuleSource {
    val name: String

    fun rules(): List<RewriteRule>
}

/** Phase 1 rules: the card families `do2:cards/{buy,play,available}/<slug>`. */
class CardRuleSource(private val catalog: CardCatalog) : RewriteRuleSource {
    override val name = "cards"

    override fun rules(): List<RewriteRule> =
        CardFamily.entries.flatMap { family ->
            CardPlans.slugs(family)
                .filter { CardPlans.plan(family, it, catalog) != null }
                .map { slug ->
                    RewriteRule(
                        function = CardPlans.functionId(family, slug),
                        command = CardPlans.command(family, slug),
                        rule = "cards.${family.dir}",
                    )
                }
        }
}

class JsonRuleSource(private val json: String, override val name: String) : RewriteRuleSource {
    override fun rules(): List<RewriteRule> = RuleJson.decode(json)

    companion object {
        fun fromFile(file: File) = JsonRuleSource(file.readText(), "json:${file.path}")
    }
}

object RuleJson {
    private val format = Json { prettyPrint = true; prettyPrintIndent = "  " }

    fun encode(rules: List<RewriteRule>): String = format.encodeToString(rules)

    fun decode(json: String): List<RewriteRule> = format.decodeFromString(json)
}
