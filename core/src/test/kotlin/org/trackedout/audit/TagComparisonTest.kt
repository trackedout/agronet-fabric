package org.trackedout.audit

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TagComparisonTest {
    private fun tag(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    @Test
    fun `a byte written with a suffix equals the number in the world`() {
        val differences = TagComparison.differences(tag("""{"tracked": "0b", "CustomRoleplayData": "1b"}"""), tag("""{"tracked": 0, "CustomRoleplayData": 1}"""))

        assertTrue(differences.isEmpty())
    }

    @Test
    fun `hex colours differ only by case are equal`() {
        val differences = TagComparison.differences(tag("""{"NameFormat": {"color": "#80C71F"}}"""), tag("""{"NameFormat": {"color": "#80c71f"}}"""))

        assertTrue(differences.isEmpty())
    }

    @Test
    fun `a text component equals another with a different colour case and key order`() {
        val expected = tag("""{"display": {"Name": "{\"color\":\"#80C71F\",\"text\":\"Chill Step\"}"}}""")
        val actual = tag("""{"display": {"Name": "{\"text\":\"Chill Step\",\"color\":\"#80c71f\"}"}}""")

        assertTrue(TagComparison.differences(expected, actual).isEmpty())
    }

    @Test
    fun `a different colour is reported with its path`() {
        val differences = TagComparison.differences(tag("""{"NameFormat": {"color": "#80c71f"}}"""), tag("""{"NameFormat": {"color": "#3c44aa"}}"""))

        assertEquals(listOf(FieldDifference("NameFormat.color", "\"#80c71f\"", "\"#3c44aa\"")), differences)
    }

    @Test
    fun `a missing key is reported without an actual value`() {
        val differences = TagComparison.differences(tag("""{"tracked": "0b"}"""), tag("""{"CustomModelData": 1}"""))

        assertEquals(listOf(FieldDifference("tracked", "0", null)), differences)
    }

    @Test
    fun `a stack without a tag differs in every expected key`() {
        val differences = TagComparison.differences(tag("""{"tracked": "0b"}"""), null)

        assertEquals(1, differences.size)
    }

    @Test
    fun `keys only the stack has are ignored`() {
        val differences = TagComparison.differences(tag("""{"tracked": "0b"}"""), tag("""{"tracked": 0, "RepairCost": 0}"""))

        assertTrue(differences.isEmpty())
    }
}
