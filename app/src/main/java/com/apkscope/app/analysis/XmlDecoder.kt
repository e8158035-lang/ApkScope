package com.apkscope.app.analysis

import android.content.res.Resources
import android.content.res.XmlResourceParser
import org.xmlpull.v1.XmlPullParser

/** Turns a compiled (binary) Android XML into readable text, resolving resource references. */
object XmlDecoder {
    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"

    fun refName(v: String?, res: Resources?): String? {
        if (v == null || res == null || !v.startsWith("@")) return v
        val id = v.substring(1).toIntOrNull(16) ?: return v
        if (id == 0) return "@null"
        return try {
            "@" + res.getResourceName(id).substringAfter(':')
        } catch (e: Throwable) {
            v
        }
    }

    private fun esc(s: String) =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun decode(p: XmlResourceParser, res: Resources?): String {
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        var depth = 0
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                sb.append("  ".repeat(depth)).append('<').append(p.name)
                for (i in 0 until p.attributeCount) {
                    val ns: String? = p.getAttributeNamespace(i)
                    val prefix = when {
                        ns == ANDROID_NS -> "android:"
                        ns.isNullOrEmpty() -> ""
                        ns.endsWith("res-auto") -> "app:"
                        else -> "ns:"
                    }
                    var name: String? = p.getAttributeName(i)
                    if (name.isNullOrEmpty()) name = "attr_" + Integer.toHexString(p.getAttributeNameResource(i))
                    val value = refName(p.getAttributeValue(i), res) ?: ""
                    sb.append('\n').append("  ".repeat(depth + 2))
                        .append(prefix).append(name).append("=\"").append(esc(value)).append('"')
                }
                sb.append(">\n")
                depth++
            } else if (ev == XmlPullParser.END_TAG) {
                depth--
                sb.append("  ".repeat(maxOf(depth, 0))).append("</").append(p.name).append(">\n")
            } else if (ev == XmlPullParser.TEXT) {
                val t = p.text?.trim()
                if (!t.isNullOrEmpty()) sb.append("  ".repeat(depth)).append(esc(t)).append('\n')
            }
            ev = p.next()
        }
        return sb.toString()
    }
}
