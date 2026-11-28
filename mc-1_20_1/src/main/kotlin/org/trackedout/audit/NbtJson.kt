package org.trackedout.audit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.minecraft.nbt.AbstractNbtList
import net.minecraft.nbt.AbstractNbtNumber
import net.minecraft.nbt.NbtCompound
import net.minecraft.nbt.NbtDouble
import net.minecraft.nbt.NbtElement
import net.minecraft.nbt.NbtFloat
import net.minecraft.nbt.NbtString

/** Turns an item's NBT into JSON, with every integer type as a number and every string as it is. */
object NbtJson {
    fun toJson(compound: NbtCompound): JsonObject =
        JsonObject(compound.keys.sorted().associateWith { key -> toJson(compound.get(key)!!) })

    private fun toJson(element: NbtElement): JsonElement =
        when (element) {
            is NbtCompound -> toJson(element)
            is NbtString -> JsonPrimitive(element.asString())
            is AbstractNbtList<*> -> JsonArray(element.map { toJson(it) })
            is NbtFloat, is NbtDouble -> JsonPrimitive((element as AbstractNbtNumber).doubleValue())
            is AbstractNbtNumber -> JsonPrimitive(element.longValue())
            else -> JsonPrimitive(element.toString())
        }
}
