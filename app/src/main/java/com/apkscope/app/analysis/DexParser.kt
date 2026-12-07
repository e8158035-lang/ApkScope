package com.apkscope.app.analysis

import java.nio.ByteBuffer
import java.nio.ByteOrder

class DexClass(val name: String, val superName: String, val methods: List<String>)

class DexResult(
    val strings: List<String>,
    val classes: List<DexClass>,
    val methodRefs: List<String>
)

/** Minimal, dependency-free DEX reader: strings, types, method refs and class definitions. */
object DexParser {

    private fun pretty(desc: String): String =
        if (desc.length > 2 && desc[0] == 'L' && desc.last() == ';')
            desc.substring(1, desc.length - 1).replace('/', '.')
        else desc

    fun parse(data: ByteArray): DexResult {
        if (data.size < 0x70) return DexResult(emptyList(), emptyList(), emptyList())
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        fun u32(o: Int): Int = b.getInt(o)

        val stringIdsSize = u32(0x38)
        val stringIdsOff = u32(0x3C)
        val typeIdsSize = u32(0x40)
        val typeIdsOff = u32(0x44)
        val methodIdsSize = u32(0x58)
        val methodIdsOff = u32(0x5C)
        val classDefsSize = u32(0x60)
        val classDefsOff = u32(0x64)

        val strings = ArrayList<String>(maxOf(stringIdsSize, 0))
        for (i in 0 until stringIdsSize) {
            var p = u32(stringIdsOff + i * 4)
            if (p < 0 || p >= data.size) { strings.add(""); continue }
            while (p < data.size && (data[p].toInt() and 0x80) != 0) p++   // skip ULEB128 length
            p++
            val start = p
            while (p < data.size && data[p].toInt() != 0) p++
            strings.add(String(data, start, p - start, Charsets.UTF_8))
        }

        fun str(i: Int): String = if (i in 0 until strings.size) strings[i] else ""

        val types = ArrayList<String>(maxOf(typeIdsSize, 0))
        for (i in 0 until typeIdsSize) types.add(str(u32(typeIdsOff + i * 4)))
        fun type(i: Int): String = if (i in 0 until types.size) types[i] else ""

        val methodNames = ArrayList<String>(maxOf(methodIdsSize, 0))
        val methodRefs = ArrayList<String>(maxOf(methodIdsSize, 0))
        for (i in 0 until methodIdsSize) {
            val o = methodIdsOff + i * 8
            val cls = b.getShort(o).toInt() and 0xFFFF
            val name = str(u32(o + 4))
            methodNames.add(name)
            methodRefs.add(type(cls) + "->" + name)
        }

        val classes = ArrayList<DexClass>(maxOf(classDefsSize, 0))
        for (i in 0 until classDefsSize) {
            val o = classDefsOff + i * 32
            val clsName = pretty(type(u32(o)))
            val superIdx = u32(o + 8)
            val superName = if (superIdx == -1) "" else pretty(type(superIdx))
            val dataOff = u32(o + 24)
            val methods = ArrayList<String>()
            if (dataOff > 0 && dataOff < data.size) {
                try {
                    var p = dataOff
                    fun uleb(): Int {
                        var r = 0
                        var s = 0
                        while (true) {
                            val x = data[p++].toInt() and 0xFF
                            r = r or ((x and 0x7F) shl s)
                            if ((x and 0x80) == 0) break
                            s += 7
                        }
                        return r
                    }
                    val sf = uleb()
                    val inf = uleb()
                    val dm = uleb()
                    val vm = uleb()
                    repeat(sf + inf) { uleb(); uleb() }
                    var idx = 0
                    repeat(dm) {
                        idx += uleb(); uleb(); uleb()
                        if (idx in 0 until methodNames.size) methods.add(methodNames[idx])
                    }
                    idx = 0
                    repeat(vm) {
                        idx += uleb(); uleb(); uleb()
                        if (idx in 0 until methodNames.size) methods.add(methodNames[idx])
                    }
                } catch (ex: Throwable) { /* truncated class data: keep what we have */ }
            }
            classes.add(DexClass(clsName, superName, methods))
        }
        return DexResult(strings, classes, methodRefs)
    }
}
