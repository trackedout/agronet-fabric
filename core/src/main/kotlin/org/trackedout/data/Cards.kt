package org.trackedout.data

// Supports "moment_of_clarity" (the bare name of a "do2:moment_of_clarity" key), "✲ Moment of Clarity ✲", or "MOC"
fun findBrillianceCard(brillianceCards: Map<String, BrillianceCard>, cardKey: String): BrillianceCard? {
//    logger.info("Finding card with key: $cardKey. Existing card keys are: ${brillianceCards.entries.map { "${it.key}:${it.value.shorthand}" }}")
    return brillianceCards.entries.find { (key, value) ->
        key.substringAfter(':').equals(cardKey, ignoreCase = true) || value.shorthand == cardKey || value.tag.display.name == cardKey
    }?.value//?.apply { print("Found card for $cardKey: $this") }
}

// Supports "moment_of_clarity", "✲ Moment of Clarity ✲", or "MOC"
fun Map<String, BrillianceCard>.find(cardKey: String): BrillianceCard? {
    return findBrillianceCard(this, cardKey)
}

fun Map<String, BrillianceCard>.sortedList(): Collection<BrillianceCard> {
    return this.values.sortedWith(
        compareByDescending<BrillianceCard> { it.emberValue ?: 999 }
            .thenBy { it.tag.nameFormat?.color }
            .thenBy { it.name },
    )
}
