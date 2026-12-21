package com.dparadox.vaultx.data.files

import java.io.File
import java.util.zip.ZipFile

/**
 * Pure-Kotlin, read-only DEX parser written for VaultX (MT Manager style class
 * browser). Parses the DEX header, string/type/proto/field/method id tables and
 * class_defs + class_data_item, so classes, their fields and their methods can
 * be listed. It does NOT decode bytecode / smali and never modifies anything.
 *
 * Malformed input is reported through [Result]; table sizes are capped so a
 * hostile or corrupt file cannot exhaust memory.
 */
object DexParser {

    data class DexField(
        val name: String,
        val type: String,
        val accessFlags: Int,
        val isStatic: Boolean
    )

    data class DexMethod(
        val name: String,
        /** Rendered prototype, e.g. "(Ljava/lang/String;I)V". */
        val proto: String,
        val returnType: String,
        val parameterTypes: List<String>,
        val accessFlags: Int,
        /** true = direct (static/private/constructor), false = virtual. */
        val isDirect: Boolean,
        /** Offset of the code_item, or 0 for abstract/native methods. */
        val codeOffset: Int
    )

    data class DexClass(
        val descriptor: String,
        val superclass: String?,
        val sourceFile: String?,
        val accessFlags: Int,
        val interfaces: List<String>,
        val fields: List<DexField>,
        val methods: List<DexMethod>
    )

    data class DexFile(
        /** DEX version from the magic, e.g. "035". */
        val version: String,
        val strings: List<String>,
        val types: List<String>,
        val classes: List<DexClass>,
        val fieldIdCount: Int,
        val methodIdCount: Int,
        /** true when a safety cap cut a table short. */
        val truncated: Boolean
    ) {
        /** Every method of every class, paired with its class descriptor. */
        fun allMethods(): List<Pair<String, DexMethod>> =
            classes.flatMap { c -> c.methods.map { c.descriptor to it } }
    }

    private const val MAX_STRINGS = 200_000
    private const val MAX_TYPES = 100_000
    private const val MAX_PROTOS = 100_000
    private const val MAX_FIELD_IDS = 200_000
    private const val MAX_METHOD_IDS = 200_000
    private const val MAX_CLASSES = 100_000
    private const val MAX_STRING_CHARS = 100_000
    private const val MAX_DEX_BYTES = 128 * 1024 * 1024
    private const val NO_INDEX = -1 // 0xFFFFFFFF read as signed

    /** Names of classes*.dex entries inside an APK, in zip order. */
    fun dexEntriesInApk(apk: File): List<String> = runCatching {
        ZipFile(apk).use { z ->
            z.entries().asSequence()
                .map { it.name }
                .filter { it.matches(Regex("classes\\d*\\.dex")) }
                .toList()
        }
    }.getOrElse { emptyList() }

    fun parseFile(file: File): Result<DexFile> = runCatching {
        require(file.isFile) { "Not a file: ${file.name}" }
        require(file.length() <= MAX_DEX_BYTES) { "DEX too large to inspect (${file.length()} bytes)" }
        parse(file.readBytes()).getOrThrow()
    }

    fun parseFromApk(apk: File, entry: String): Result<DexFile> = runCatching {
        ZipFile(apk).use { z ->
            val e = z.getEntry(entry) ?: error("Not found inside APK: $entry")
            require(!e.isDirectory) { "That is a folder" }
            require(e.size in 0..MAX_DEX_BYTES.toLong()) { "$entry too large to inspect (${e.size} bytes)" }
            val bytes = z.getInputStream(e).use { it.readBytes() }
            parse(bytes).getOrThrow()
        }
    }

    fun parse(bytes: ByteArray): Result<DexFile> = runCatching {
        val r = Reader(bytes)
        require(bytes.size >= 112) { "Too small to be a DEX file (${bytes.size} bytes)" }
        val magic = String(bytes, 0, 4, Charsets.US_ASCII)
        require(magic == "dex\n") {
            if (magic == "dey\n") "Optimized DEX (odex) is not supported"
            else "Not a DEX file (bad magic)"
        }
        val version = String(bytes, 4, 3, Charsets.US_ASCII)
        val endian = r.u32(40)
        require(endian == 0x12345678) { "Only little-endian DEX files are supported" }

        var truncated = false
        fun capped(size: Int, cap: Int): Int {
            if (size > cap) truncated = true
            return size.coerceIn(0, cap)
        }
        // How many fixed-size items actually fit between [off] and EOF.
        fun fits(off: Int, size: Int, itemBytes: Int, cap: Int): Int {
            if (off < 0 || off > bytes.size) { truncated = true; return 0 }
            val room = (bytes.size - off) / itemBytes
            if (size > room) truncated = true
            return capped(minOf(size, room), cap)
        }

        // ---- string_ids -> strings (MUTF-8) ----
        val stringIdsOff = r.u32(60)
        val stringTotal = fits(stringIdsOff, r.u32(56), 4, MAX_STRINGS)
        val strings = ArrayList<String>(stringTotal)
        for (i in 0 until stringTotal) {
            val off = r.u32(stringIdsOff + i * 4)
            strings += r.mutf8String(off)
        }
        fun str(idx: Int): String = strings.getOrElse(idx) { "<string#$idx>" }

        // ---- type_ids ----
        val typeIdsOff = r.u32(68)
        val typeTotal = fits(typeIdsOff, r.u32(64), 4, MAX_TYPES)
        val types = ArrayList<String>(typeTotal)
        for (i in 0 until typeTotal) types += str(r.u32(typeIdsOff + i * 4))
        fun type(idx: Int): String = types.getOrElse(idx) { "<type#$idx>" }

        // ---- proto_ids ----
        data class Proto(val returnType: String, val params: List<String>) {
            fun render(): String = params.joinToString(",", "(", ")") + returnType
        }
        val protoIdsOff = r.u32(76)
        val protoTotal = fits(protoIdsOff, r.u32(72), 12, MAX_PROTOS)
        val protos = ArrayList<Proto>(protoTotal)
        for (i in 0 until protoTotal) {
            val base = protoIdsOff + i * 12
            val returnType = type(r.u32(base + 4))
            val paramsOff = r.u32(base + 8)
            protos += Proto(returnType, r.typeList(paramsOff).map { type(it) })
        }

        // ---- field_ids / method_ids ----
        data class FieldId(val classIdx: Int, val typeIdx: Int, val nameIdx: Int)
        data class MethodId(val classIdx: Int, val protoIdx: Int, val nameIdx: Int)
        val fieldIdsOff = r.u32(84)
        val fieldTotal = fits(fieldIdsOff, r.u32(80), 8, MAX_FIELD_IDS)
        val fieldIds = ArrayList<FieldId>(fieldTotal)
        for (i in 0 until fieldTotal) {
            val base = fieldIdsOff + i * 8
            fieldIds += FieldId(r.u16(base), r.u16(base + 2), r.u32(base + 4))
        }
        val methodIdsOff = r.u32(92)
        val methodTotal = fits(methodIdsOff, r.u32(88), 8, MAX_METHOD_IDS)
        val methodIds = ArrayList<MethodId>(methodTotal)
        for (i in 0 until methodTotal) {
            val base = methodIdsOff + i * 8
            methodIds += MethodId(r.u16(base), r.u16(base + 2), r.u32(base + 4))
        }

        // ---- class_defs + class_data_item ----
        val classDefsOff = r.u32(100)
        val classTotal = fits(classDefsOff, r.u32(96), 32, MAX_CLASSES)
        val classes = ArrayList<DexClass>(classTotal)
        for (i in 0 until classTotal) {
            val base = classDefsOff + i * 32
            val descriptor = type(r.u32(base))
            val access = r.u32(base + 4)
            val superclassIdx = r.u32(base + 8)
            val interfacesOff = r.u32(base + 12)
            val sourceIdx = r.u32(base + 16)
            val classDataOff = r.u32(base + 24)

            val fields = ArrayList<DexField>()
            val methods = ArrayList<DexMethod>()
            if (classDataOff != 0 && classDataOff in 0 until bytes.size) {
                runCatching {
                    var p = classDataOff
                    fun uleb(): Int { val (v, n) = r.uleb128(p); p = n; return v }
                    val staticCount = uleb().coerceIn(0, MAX_FIELD_IDS)
                    val instanceCount = uleb().coerceIn(0, MAX_FIELD_IDS)
                    val directCount = uleb().coerceIn(0, MAX_METHOD_IDS)
                    val virtualCount = uleb().coerceIn(0, MAX_METHOD_IDS)

                    var fieldIdx = 0
                    repeat(staticCount + instanceCount) { n ->
                        fieldIdx += uleb()
                        val flags = uleb()
                        val id = fieldIds.getOrNull(fieldIdx) ?: return@repeat
                        fields += DexField(str(id.nameIdx), type(id.typeIdx), flags, n < staticCount)
                    }
                    var methodIdx = 0
                    repeat(directCount + virtualCount) { n ->
                        // Diff encoding restarts for the virtual list.
                        if (n == directCount) methodIdx = 0
                        methodIdx += uleb()
                        val flags = uleb()
                        val codeOff = uleb()
                        val id = methodIds.getOrNull(methodIdx) ?: return@repeat
                        val proto = protos.getOrNull(id.protoIdx)
                        methods += DexMethod(
                            name = str(id.nameIdx),
                            proto = proto?.render() ?: "(?)",
                            returnType = proto?.returnType ?: "?",
                            parameterTypes = proto?.params ?: emptyList(),
                            accessFlags = flags,
                            isDirect = n < directCount,
                            codeOffset = codeOff
                        )
                    }
                }
            }

            classes += DexClass(
                descriptor = descriptor,
                superclass = if (superclassIdx == NO_INDEX) null else type(superclassIdx),
                sourceFile = if (sourceIdx == NO_INDEX) null else str(sourceIdx),
                accessFlags = access,
                interfaces = r.typeList(interfacesOff).map { type(it) },
                fields = fields,
                methods = methods
            )
        }

        DexFile(version, strings, types, classes, fieldIds.size, methodIds.size, truncated)
    }

    /** Human-readable access flags, e.g. "public static final". */
    fun accessString(flags: Int): String {
        val names = listOf(
            0x0001 to "public", 0x0002 to "private", 0x0004 to "protected",
            0x0008 to "static", 0x0010 to "final", 0x0020 to "synchronized",
            0x0040 to "volatile/bridge", 0x0080 to "transient/varargs",
            0x0100 to "native", 0x0200 to "interface", 0x0400 to "abstract",
            0x0800 to "strictfp", 0x1000 to "synthetic", 0x2000 to "annotation",
            0x4000 to "enum", 0x10000 to "constructor", 0x20000 to "declared-synchronized"
        )
        return names.filter { flags and it.first != 0 }.joinToString(" ") { it.second }
    }

    /** "Lcom/example/Foo;" -> "com.example.Foo"; primitives/arrays kept readable. */
    fun prettyType(descriptor: String): String = when {
        descriptor.startsWith("L") && descriptor.endsWith(";") ->
            descriptor.substring(1, descriptor.length - 1).replace('/', '.')
        descriptor.startsWith("[") -> prettyType(descriptor.substring(1)) + "[]"
        else -> when (descriptor) {
            "V" -> "void"; "Z" -> "boolean"; "B" -> "byte"; "C" -> "char"
            "S" -> "short"; "I" -> "int"; "J" -> "long"; "F" -> "float"; "D" -> "double"
            else -> descriptor
        }
    }

    private class Reader(private val b: ByteArray) {
        fun u16(off: Int): Int {
            if (off < 0 || off + 2 > b.size) return 0
            return (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
        }

        fun u32(off: Int): Int {
            if (off < 0 || off + 4 > b.size) return 0
            return (b[off].toInt() and 0xFF) or
                ((b[off + 1].toInt() and 0xFF) shl 8) or
                ((b[off + 2].toInt() and 0xFF) shl 16) or
                ((b[off + 3].toInt() and 0xFF) shl 24)
        }

        /** Returns value to next offset. At most 5 bytes; garbage yields 0. */
        fun uleb128(off: Int): Pair<Int, Int> {
            var result = 0
            var shift = 0
            var p = off
            while (p in b.indices && shift < 35) {
                val byte = b[p].toInt() and 0xFF
                p++
                result = result or ((byte and 0x7F) shl shift)
                if (byte and 0x80 == 0) return result to p
                shift += 7
            }
            return result to p
        }

        /** type_list: u32 size followed by that many u16 type indices. */
        fun typeList(off: Int): List<Int> {
            if (off == 0 || off < 0 || off + 4 > b.size) return emptyList()
            val size = u32(off).coerceIn(0, 4096)
            val out = ArrayList<Int>(size)
            for (i in 0 until size) out += u16(off + 4 + i * 2)
            return out
        }

        /** string_data_item: uleb128 UTF-16 length, then MUTF-8 bytes + NUL. */
        fun mutf8String(off: Int): String {
            if (off < 0 || off >= b.size) return "<bad string offset>"
            val (utf16Len, start) = uleb128(off)
            if (utf16Len < 0 || utf16Len > MAX_STRING_CHARS) return "<string too long>"
            val sb = StringBuilder(minOf(utf16Len, 1024))
            var p = start
            while (p < b.size && sb.length < MAX_STRING_CHARS) {
                val c = b[p].toInt() and 0xFF
                when {
                    c == 0 -> return sb.toString()
                    c < 0x80 -> { sb.append(c.toChar()); p += 1 }
                    c and 0xE0 == 0xC0 && p + 1 < b.size -> {
                        val c2 = b[p + 1].toInt() and 0x3F
                        sb.append((((c and 0x1F) shl 6) or c2).toChar()); p += 2
                    }
                    c and 0xF0 == 0xE0 && p + 2 < b.size -> {
                        val c2 = b[p + 1].toInt() and 0x3F
                        val c3 = b[p + 2].toInt() and 0x3F
                        sb.append((((c and 0x0F) shl 12) or (c2 shl 6) or c3).toChar()); p += 3
                    }
                    else -> { sb.append('�'); p += 1 }
                }
            }
            return sb.toString()
        }
    }
}
