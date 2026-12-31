package org.telegram.tlgen.lang

import java.io.File

object TlgenNames {
    private val javaKeywords = setOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
        "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
        "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private",
        "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
        "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null",
    )

    fun defaultJavaName(tlName: String): String =
        if (tlName in javaKeywords) "is" + tlName.replaceFirstChar { it.uppercase() } else tlName
}

class TypeMap(val map: Map<String, String>, private val enums: Set<String> = emptySet()) {
    operator fun get(tlType: String): String? = map[tlType]

    fun isEnum(tlType: String): Boolean = tlType in enums

    companion object {
        fun parse(files: Collection<File>): TypeMap {
            val map = LinkedHashMap<String, String>()
            for (file in files) file.readLines().forEachIndexed { i, raw ->
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) return@forEachIndexed
                val m = Regex("^type\\s+([A-Za-z0-9_.]+)\\s*=\\s*([A-Za-z0-9_.]+)$").find(line)
                    ?: throw TlgenException("${file.path}:${i + 1}: expected: type <TlType> = <JavaClass>")
                map.put(m.groupValues[1], m.groupValues[2])?.let { throw TlgenException("${file.path}:${i + 1}: ${m.groupValues[1]} is already $it") }
            }
            return TypeMap(map)
        }
    }
}
