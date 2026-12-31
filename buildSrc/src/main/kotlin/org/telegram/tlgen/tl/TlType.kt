/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.tlgen.tl

enum class TlPrimitive { INT, LONG, DOUBLE, STRING, BYTES, INT256 }

sealed interface TlType {

    sealed interface Value : TlType

    data class Primitive(val primitive: TlPrimitive) : Value

    data class Vector(val element: Value) : Value

    data class Object(val name: String, val bareConstructor: String? = null) : Value

    data object Generic : Value

    data object Flags : TlType

    data class FlagTrue(val flags: String, val bit: Int) : TlType

    data class FlagOptional(val flags: String, val bit: Int, val type: Value) : TlType

    val referencedType: String?
        get() = when (this) {
            is Object -> name
            is Vector -> element.referencedType
            is FlagOptional -> type.referencedType
            is Primitive, Generic, Flags, is FlagTrue -> null
        }

    val bareConstructorUsed: String?
        get() = when (this) {
            is Object -> bareConstructor
            is Vector -> element.bareConstructorUsed
            is FlagOptional -> type.bareConstructorUsed
            is Primitive, Generic, Flags, is FlagTrue -> null
        }

    companion object {
        fun parse(text: String, flagFields: Set<String>): TlType {
            if (text.length > 2 && text.first() == '(' && text.last() == ')') {
                return parse(text.substring(1, text.length - 1), flagFields)
            }
            when (text) {
                "#" -> return Flags
                "X", "!X" -> return Generic
                "int", "int32" -> return Primitive(TlPrimitive.INT)
                "long" -> return Primitive(TlPrimitive.LONG)
                "int256" -> return Primitive(TlPrimitive.INT256)
                "bytes" -> return Primitive(TlPrimitive.BYTES)
                "string" -> return Primitive(TlPrimitive.STRING)
                "double" -> return Primitive(TlPrimitive.DOUBLE)
            }
            for (flags in flagFields) {
                if (text.length > flags.length && text.startsWith(flags) && text[flags.length] == '.') {
                    val question = text.indexOf('?', startIndex = flags.length)
                    val bit = text.substring(flags.length + 1, question).toInt()
                    val inner = text.substring(question + 1)
                    return if (inner == "true") {
                        FlagTrue(flags, bit)
                    } else {
                        FlagOptional(flags, bit, parse(inner, flagFields) as Value)
                    }
                }
            }
            if (text.startsWith("Vector") || text.startsWith("vector")) {
                return Vector(parse(text.substring(7, text.length - 1), flagFields) as Value)
            }
            return Object(text)
        }
    }
}
