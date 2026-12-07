package com.apkscope.app.analysis

data class ComponentInfo(
    val type: String,
    val name: String,
    val exported: String,
    val permission: String,
    val filters: List<String>
)

data class WidgetInfo(
    val file: String,
    val widget: String,
    val id: String,
    val text: String,
    val onClick: String,
    val extra: String
)

data class ClassInfo(val name: String, val superName: String, val methods: List<String>)
data class ApiHit(val category: String, val api: String, val count: Int)
data class LibInfo(val name: String, val classes: Int)
data class LiveEvent(val time: Long, val kind: String, val screen: String, val target: String)

data class Report(
    val apkPath: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val md5: String,
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: String,
    val minSdk: String,
    val targetSdk: String,
    val permissions: List<String>,
    val features: List<String>,
    val appFlags: List<String>,
    val components: List<ComponentInfo>,
    val manifestXml: String,
    val layouts: Map<String, String>,
    val widgets: List<WidgetInfo>,
    val totalClasses: Int,
    val dexCount: Int,
    val classes: List<ClassInfo>,
    val libs: List<LibInfo>,
    val strings: List<String>,
    val urls: List<String>,
    val emails: List<String>,
    val ips: List<String>,
    val secrets: List<String>,
    val apiHits: List<ApiHit>,
    val nativeLibs: List<String>,
    val assets: List<String>,
    val entries: List<Pair<String, Long>>,
    val signers: List<String>,
    val frameworks: List<String>,
    val notes: List<String>
)
