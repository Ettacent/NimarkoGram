/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.tlgen.schema

import org.telegram.tlgen.tl.TlCombinator
import org.telegram.tlgen.tl.TlLayer
import org.telegram.tlgen.tl.TlParam
import org.telegram.tlgen.tl.TlSchemeLoader
import org.telegram.tlgen.tl.TlType
import java.io.File

data class TlDef(
    val combinator: TlCombinator,
    val isMethod: Boolean,
    val layers: List<Int>,
    val encrypted: Boolean,
) {
    val magic: UInt get() = combinator.id
    val name: String get() = combinator.predicate
    val type: String get() = combinator.type
    val params: List<TlParam> get() = combinator.params
    val firstLayer: Int get() = layers.first()
    val lastLayer: Int get() = layers.last()
}

val TlType.flagBit: Pair<String, Int>?
    get() = when (this) {
        is TlType.FlagTrue -> flags to bit
        is TlType.FlagOptional -> flags to bit
        else -> null
    }

class TlgenSchema(dir: File, val actualLayer: Int) {
    private val layers: Map<Int, TlLayer>
    private val byMagic: Map<UInt, List<TlDef>>

    init {
        val history = TlSchemeLoader.load(dir, actualLayer)
        layers = history.layers.associateBy { it.number }

        val found = LinkedHashMap<Pair<TlCombinator, Boolean>, MutableList<Int>>()
        for (layer in history.layers) {
            layer.constructors.forEach { found.getOrPut(it to false) { mutableListOf() }.add(layer.number) }
            layer.methods.forEach { found.getOrPut(it to true) { mutableListOf() }.add(layer.number) }
        }
        history.endToEnd.constructors.forEach { found.getOrPut(it to false) { mutableListOf() }.add(0) }

        byMagic = found.entries
            .map { (k, l) -> TlDef(k.first, k.second, l.sorted().distinct(), encrypted = 0 in l) }
            .groupBy { it.magic }
    }

    fun actualMethods(): List<TlDef> = layers.getValue(actualLayer).methods.map { latest(it.id, method = true)!! }

    fun actualConstructors(type: String): List<TlDef> =
        layers.getValue(actualLayer).constructors.filter { it.type == type }.map { latest(it.id, method = false)!! }

    fun find(magic: UInt): List<TlDef> = byMagic[magic] ?: emptyList()

    fun latest(magic: UInt, method: Boolean): TlDef? = find(magic).filter { it.isMethod == method }
        .maxByOrNull { d -> d.layers.filter { it > 0 }.maxOrNull() ?: 0 }

    fun byName(name: String, layer: Int, method: Boolean): TlDef? {
        val s = layers[layer] ?: return null
        val o = (if (method) s.methods else s.constructors).firstOrNull { it.predicate == name } ?: return null
        return find(o.id).firstOrNull { layer in it.layers && it.isMethod == method }
    }

    fun actual(magic: UInt): TlDef? = find(magic).firstOrNull { actualLayer in it.layers }
}
