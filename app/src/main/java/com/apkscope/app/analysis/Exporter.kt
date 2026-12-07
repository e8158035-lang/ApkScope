package com.apkscope.app.analysis

import android.content.Context
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object Exporter {

    fun writePrompt(ctx: Context, r: Report, prompt: String): File {
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val f = File(dir, "${r.packageName.ifBlank { "app" }}_PROMPT.md")
        f.writeText(prompt)
        return f
    }

    fun exportZip(ctx: Context, r: Report, prompt: String, live: List<LiveEvent>, full: Boolean): File {
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val out = File(dir, "${r.packageName.ifBlank { "app" }}_apkscope${if (full) "_full" else ""}.zip")
        val used = HashSet<String>()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(out))).use { z ->
            fun put(name: String, text: String) {
                if (!used.add(name)) return
                z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry()
            }
            put("PROMPT.md", prompt)
            put("AndroidManifest.decoded.xml", r.manifestXml)
            r.layouts.forEach { (path, xml) -> put("decoded/$path", xml) }
            put("report/summary.txt", buildString {
                appendLine("${r.label} (${r.packageName}) ${r.versionName} [${r.versionCode}]")
                appendLine("SHA-256 ${r.sha256}\nMD5 ${r.md5}\nminSdk ${r.minSdk} targetSdk ${r.targetSdk}")
                appendLine("\nSigners:"); r.signers.forEach { appendLine(it) }
                appendLine("\nApp flags:"); r.appFlags.forEach { appendLine(it) }
                appendLine("\nFrameworks: ${r.frameworks}")
                appendLine("\nNotes:"); r.notes.forEach { appendLine(it) }
            })
            put("report/permissions.txt", r.permissions.joinToString("\n"))
            put("report/components.txt", r.components.joinToString("\n") {
                "${it.type} ${it.name} exported=${it.exported} perm=${it.permission}\n    " + it.filters.joinToString("\n    ")
            })
            put("report/widgets.txt", r.widgets.joinToString("\n") {
                "${it.file} | ${it.widget} | id=${it.id} | text=${it.text} | onClick=${it.onClick} | ${it.extra}"
            })
            put("report/classes.txt", r.classes.joinToString("\n") {
                "${it.name} extends ${it.superName}\n    " + it.methods.joinToString("\n    ")
            })
            put("report/libraries.txt", r.libs.joinToString("\n") { "${it.name}: ${it.classes}" })
            put("report/api_usage.txt", r.apiHits.joinToString("\n") { "${it.category} | ${it.api} x${it.count}" })
            put("report/strings.txt", r.strings.joinToString("\n"))
            put("report/urls.txt", r.urls.joinToString("\n"))
            put("report/emails_ips.txt", (r.emails + r.ips).joinToString("\n"))
            put("report/secrets.txt", r.secrets.joinToString("\n"))
            put("report/native_libs.txt", r.nativeLibs.joinToString("\n"))
            put("report/assets.txt", r.assets.joinToString("\n"))
            put("report/entries.txt", r.entries.joinToString("\n") { "${it.second}\t${it.first}" })
            if (live.isNotEmpty()) put("live/events.txt", live.joinToString("\n") { "${it.time}\t${it.kind}\t${it.screen}\t${it.target}" })

            if (full) {
                try {
                    ZipFile(File(r.apkPath)).use { zf ->
                        for (e in zf.entries().toList()) {
                            if (e.isDirectory) continue
                            val n = e.name
                            if (n.endsWith(".xml") && (n.startsWith("res/") || n == "AndroidManifest.xml")) continue
                            val target = "raw/$n"
                            if (!used.add(target)) continue
                            try {
                                z.putNextEntry(ZipEntry(target))
                                zf.getInputStream(e).use { it.copyTo(z) }
                                z.closeEntry()
                            } catch (ex: Throwable) { }
                        }
                    }
                } catch (ex: Throwable) { }
            }
        }
        return out
    }
}
