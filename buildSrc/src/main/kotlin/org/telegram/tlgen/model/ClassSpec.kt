package org.telegram.tlgen.model

sealed class ParamKind {
    abstract val javaType: String

    object Flags : ParamKind() { override val javaType = "int" }
    object True : ParamKind() { override val javaType = "boolean" }

    data class Primitive(val prim: Prim, val boxed: Boolean = false) : ParamKind() {
        override val javaType: String get() = if (boxed) prim.boxed!! else prim.javaType
        val isNullable: Boolean get() = boxed || prim.boxed == null
    }

    data class Obj(override val javaType: String) : ParamKind()

    data class Vec(val item: VecItem) : ParamKind() {
        override val javaType: String get() = "ArrayList<${item.javaType}>"
    }
}

enum class Prim(val javaType: String, val read: String, val write: String, val boxed: String? = null) {
    INT("int", "readInt32", "writeInt32", "Integer"),
    LONG("long", "readInt64", "writeInt64", "Long"),
    DOUBLE("double", "readDouble", "writeDouble", "Double"),
    STRING("String", "readString", "writeString"),
    BYTES("byte[]", "readByteArray", "writeByteArray"),
    BUFFER("NativeByteBuffer", "readByteBuffer", "writeByteBuffer"),
    BOOL("boolean", "readBool", "writeBool", "Boolean"),
    INT256("byte[]", "readData", "writeBytes"),
}

sealed class VecItem {
    abstract val javaType: String

    data class Primitive(val kind: VecPrim) : VecItem() {
        override val javaType: String get() = kind.javaType
    }

    object IntAsLong : VecItem() { override val javaType = "Long" }

    data class Obj(override val javaType: String, val isEnum: Boolean = false) : VecItem()
}

enum class VecPrim(val javaType: String, val suffix: String) {
    INT("Integer", "Int"),
    LONG("Long", "Long"),
    STRING("String", "String"),
    BYTES("byte[]", "ByteArray"),
}

data class FlagRef(val field: String, val bit: Int)

data class ParamSpec(
    val tlName: String,
    val javaName: String,
    val kind: ParamKind,
    val flag: FlagRef?,
    val convert: MethodRef? = null,
    val isDropped: Boolean = false,
)

data class MethodRef(val name: String, val import: String)

data class FieldSpec(
    val name: String,
    val javaType: String,
    val init: String?,
    val isPrivate: Boolean = false,
)

enum class ClassKind {
    CONSTRUCTOR, METHOD, ABSTRACT,
    BASE;

    val isParent: Boolean get() = this == ABSTRACT || this == BASE
}

sealed class DeserializerSpec {
    object Single : DeserializerSpec()

    data class Parent(val cases: List<String>) : DeserializerSpec()
}

data class UpgradeSpec(
    val name: String,
    val magic: UInt,
    val params: List<ParamSpec>,
    val clearedBits: List<FlagRef>,
    val setBits: List<FlagRef>,
    val droppedBits: List<FlagRef>,
)

data class ExternalSpec(val name: String, val import: String)

sealed class ResponseSpec {
    abstract val javaType: String

    data class Obj(override val javaType: String) : ResponseSpec()

    data class Enum(val item: String) : ResponseSpec() {
        override val javaType get() = "TLEnumObject<$item>"
    }

    data class Vec(val item: String) : ResponseSpec() {
        override val javaType get() = "Vector<$item>"
    }

    data class VecPrimitive(val suffix: String) : ResponseSpec() {
        override val javaType get() = if (suffix == "String") "Vector.Strings" else "Vector<Vector.$suffix>"
    }

    data class OfQuery(val field: String) : ResponseSpec() {
        override val javaType get() = "T"
    }
}

data class ClassSpec(
    val name: String,
    val kind: ClassKind,
    val superType: String,
    val tlName: String?,
    val magic: UInt?,
    val fields: List<FieldSpec>,
    val params: List<ParamSpec>,
    val read: Boolean,
    val write: Boolean,
    val autoFlags: List<AutoFlag>,
    val deserializer: DeserializerSpec?,
    val response: ResponseSpec?,
    val clearedBits: List<FlagRef> = emptyList(),
    val setBits: List<FlagRef> = emptyList(),
    val droppedBits: List<FlagRef> = emptyList(),
    val keep: Boolean = false,
    val isFinal: Boolean = false,
    val isPublic: Boolean = true,
    val upgrades: List<UpgradeSpec> = emptyList(),
    val externals: List<ExternalSpec> = emptyList(),
    val inheritedInits: List<FieldSpec> = emptyList(),
) {
    val readers: List<String> get() = listOf(name) + upgrades.map { it.name } + externals.map { it.name }
}

data class EnumSpec(val name: String, val tlName: String, val constants: List<EnumConstant>)

data class EnumConstant(val name: String, val magic: UInt)

data class AutoFlag(val flag: FlagRef, val condition: String)
