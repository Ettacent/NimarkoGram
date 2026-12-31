/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.tlgen.lang

import org.telegram.tlgen.tl.TlType
import org.telegram.tlgen.model.MethodRef


data class TlgenEntry(
    val isMethod: Boolean,
    val tlName: String,
    val magic: UInt,
    val deprecated: Boolean,
    val directives: List<Directive>,
    val line: Int,
    val open: Boolean = false,
)

data class TlgenType(
    val name: String?,
    val constructors: List<TlgenEntry>,
    val ignored: List<TlgenEntry>,
    val line: Int,
    val fields: Map<String, Int> = emptyMap(),
    val isEnum: Boolean = false,
)

sealed class Directive {
    abstract val line: Int

    data class Deserializer(override val line: Int) : Directive()

    data class Custom(val type: String, val name: String, val init: String?, override val line: Int) : Directive()

    data class Init(val name: String, val expr: String, override val line: Int) : Directive()

    data class Type(val param: String, val type: String, override val line: Int) : Directive()

    data class Boxed(val params: List<String>, override val line: Int) : Directive()

    data class Rename(val tlName: String, val javaName: String, override val line: Int) : Directive()

    data class Manual(val params: List<String>, override val line: Int) : Directive()

    data class Flag(val field: String, val bit: Int, val condition: String, override val line: Int) : Directive()

    data class Public(val fields: List<String>, override val line: Int) : Directive()

    data class Upgrade(val tlName: String, val magic: UInt, override val line: Int) : Directive()

    data class Convert(val field: String, val method: MethodRef, val oldName: String, val oldType: TlType.Value, override val line: Int) : Directive()

    data class Drop(val params: List<String>, override val line: Int) : Directive()

    data class External(val name: String, val import: String, override val line: Int) : Directive()

    data class Toggle(val name: String, override val line: Int) : Directive()
}

class TlgenException(message: String) : RuntimeException(message)
