package com.apkscope.app.analysis

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.content.res.XmlResourceParser
import android.os.Build
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.ZipFile

/**
 * Real on-device static analysis of an APK, following the same stages the REA Android workflow uses:
 * package identity -> manifest declarations -> resources/layouts -> DEX classes/strings -> API usage -> native & assets.
 */
class ApkAnalyzer(private val ctx: Context) {

    private class Manifest {
        var pkg = ""
        var vName = ""
        var vCode = ""
        var minSdk = ""
        var targetSdk = ""
        val perms = LinkedHashSet<String>()
        val features = ArrayList<String>()
        val flags = ArrayList<String>()
        val comps = ArrayList<ComponentInfo>()
    }

    fun analyze(input: File, displayName: String, progress: (String) -> Unit): Report {
        val notes = ArrayList<String>()
        progress("Detecting package type…")
        val apk = resolveApk(input, notes)
        progress("Computing SHA-256 / MD5…")
        val (sha, md5) = hashes(apk)

        // ---- package identity via the platform parser -------------------------------------------------
        val pm = ctx.packageManager
        var flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_META_DATA
        flags = flags or signingFlag()
        var pi: PackageInfo? = try { pm.getPackageArchiveInfo(apk.absolutePath, flags) } catch (e: Throwable) { null }
        if (pi == null) pi = try { pm.getPackageArchiveInfo(apk.absolutePath, 0) } catch (e: Throwable) { null }

        val ai = pi?.applicationInfo
        val res: Resources? = if (ai != null) {
            ai.sourceDir = apk.absolutePath
            ai.publicSourceDir = apk.absolutePath
            try { pm.getResourcesForApplication(ai) } catch (e: Throwable) {
                notes.add("Could not open APK resources: ${e.message}"); null
            }
        } else {
            notes.add("The Android package parser rejected this APK (corrupt, split-only or unsupported). Manifest/layout decoding is unavailable; DEX and file analysis still run.")
            null
        }
        val info: PackageInfo? = pi

        // ---- manifest -------------------------------------------------------------------------------
        val m = Manifest()
        var manifestXml = ""
        if (res != null) {
            progress("Decoding AndroidManifest.xml…")
            try { parseManifest(res, m) } catch (e: Throwable) { notes.add("Manifest parse issue: ${e.message}") }
            try {
                val p = res.assets.openXmlResourceParser("AndroidManifest.xml")
                try { manifestXml = XmlDecoder.decode(p, res) } finally { p.close() }
            } catch (e: Throwable) { notes.add("Manifest decode issue: ${e.message}") }
        }
        val pkg = m.pkg.ifBlank { info?.packageName ?: "" }
        val label = labelOf(ai, res, pkg)
        val versionName = m.vName.ifBlank { info?.versionName ?: "" }
        val versionCode = m.vCode.ifBlank { versionCodeOf(info) }
        val minSdk = m.minSdk.ifBlank { ai?.minSdkVersion?.toString() ?: "" }
        val targetSdk = m.targetSdk.ifBlank { ai?.targetSdkVersion?.toString() ?: "" }

        // ---- archive inventory ------------------------------------------------------------------------
        progress("Reading archive entries…")
        val zip = ZipFile(apk)
        val entries = zip.entries().toList().filter { !it.isDirectory }
        val entryInfo = entries.map { it.name to it.size }
        val nativeLibs = entries.map { it.name }.filter { it.startsWith("lib/") && it.endsWith(".so") }
        val assets = entries.map { it.name }.filter { it.startsWith("assets/") }
        val frameworks = detectFrameworks(entries.map { it.name })

        // ---- layouts / menus --------------------------------------------------------------------------
        val layouts = LinkedHashMap<String, String>()
        val widgets = ArrayList<WidgetInfo>()
        if (res != null) {
            val xmlEntries = entries.map { it.name }.filter { it.startsWith("res/") && it.endsWith(".xml") }.sorted()
            val layoutEntries = xmlEntries.filter { dirOf(it).startsWith("layout") }
            val menuEntries = xmlEntries.filter { dirOf(it).startsWith("menu") }
            val scanned = HashSet<String>()
            var done = 0
            for (path in layoutEntries) {
                done++
                if (done % 20 == 0) progress("Decoding layouts ($done/${layoutEntries.size})…")
                try {
                    val p = res.assets.openXmlResourceParser(path)
                    try { layouts[path] = XmlDecoder.decode(p, res) } finally { p.close() }
                    if (scanned.add(path.substringAfterLast('/'))) {
                        val p2 = res.assets.openXmlResourceParser(path)
                        try { scanLayout(path, p2, res, widgets) } finally { p2.close() }
                    }
                } catch (e: Throwable) { /* unreadable layout: skip */ }
            }
            for (path in menuEntries) {
                try {
                    val p = res.assets.openXmlResourceParser(path)
                    try { layouts[path] = XmlDecoder.decode(p, res) } finally { p.close() }
                    val p2 = res.assets.openXmlResourceParser(path)
                    try { scanMenu(path, p2, res, widgets) } finally { p2.close() }
                } catch (e: Throwable) { }
            }
            val odd = xmlEntries.count { val d = dirOf(it); d.length <= 2 }
            if (odd > 0) notes.add("$odd XML resources live in short/obfuscated folders (resource shrinking/obfuscation): their layouts cannot be classified by folder name.")
        }

        // ---- DEX --------------------------------------------------------------------------------------
        val dexEntries = entries.filter { Regex("^classes\\d*\\.dex$").matches(it.name) }.sortedBy { it.name }
        val allStrings = LinkedHashSet<String>()
        val urls = LinkedHashSet<String>()
        val emails = LinkedHashSet<String>()
        val ips = LinkedHashSet<String>()
        val secrets = LinkedHashSet<String>()
        val apiCounts = IntArray(API_TABLE.size)
        val dexClasses = ArrayList<DexClass>()
        val urlRe = Regex("https?://[^\\s\"'<>\\\\)]{4,}")
        val emailRe = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
        val ipRe = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?$")
        val secretRes = listOf(
            "Google API key" to Regex("AIza[0-9A-Za-z_\\-]{35}"),
            "AWS access key" to Regex("AKIA[0-9A-Z]{16}"),
            "Firebase DB URL" to Regex("https://[a-z0-9\\-]+\\.firebaseio\\.com"),
            "JWT" to Regex("eyJ[A-Za-z0-9_\\-]{10,}\\.[A-Za-z0-9_\\-]{10,}\\.[A-Za-z0-9_\\-]{10,}")
        )
        for ((n, e) in dexEntries.withIndex()) {
            progress("Parsing ${e.name} (${n + 1}/${dexEntries.size})…")
            try {
                val dex = DexParser.parse(zip.getInputStream(e).readBytes())
                dexClasses.addAll(dex.classes)
                for (ref in dex.methodRefs) {
                    for (i in API_TABLE.indices) if (ref.startsWith(API_TABLE[i].second)) apiCounts[i]++
                }
                for (s in dex.strings) {
                    if (s.length < 4 || s.length > 600) continue
                    if (s.indexOf("://") >= 0) {
                        val mu = urlRe.find(s)
                        if (mu != null && urls.size < 600) urls.add(mu.value)
                    }
                    if (s.indexOf('@') > 0 && s.length < 120) {
                        val me = emailRe.find(s)
                        if (me != null && emails.size < 200) emails.add(me.value)
                    }
                    if (s.length in 7..21 && s[0].isDigit() && ipRe.matches(s) && s != "0.0.0.0") ips.add(s)
                    if (s.indexOf("AIza") >= 0 || s.indexOf("AKIA") >= 0 || s.indexOf("firebaseio") >= 0 || s.startsWith("eyJ")) {
                        for ((t, re) in secretRes) re.find(s)?.let { secrets.add("$t: ${it.value}") }
                    }
                    if (s.startsWith("-----BEGIN") && s.contains("PRIVATE KEY")) secrets.add("Private key block")
                    if (isTypeNoise(s)) continue
                    if (allStrings.size < 40000) allStrings.add(s)
                }
            } catch (t: Throwable) {
                notes.add("Could not parse ${e.name}: ${t.message}")
            }
        }
        zip.close()

        // ---- classes & libraries -----------------------------------------------------------------------
        progress("Classifying ${dexClasses.size} classes…")
        val libCounts = LinkedHashMap<String, Int>()
        val appClasses = ArrayList<DexClass>()
        for (c in dexClasses) {
            val lib = LIBS.firstOrNull { c.name.startsWith(it.first) }
            if (lib != null) { libCounts[lib.second] = (libCounts[lib.second] ?: 0) + 1; continue }
            if (GENERIC.any { c.name.startsWith(it) }) continue
            if (c.name.contains(".R$") || c.name.endsWith(".R")) continue
            appClasses.add(c)
        }
        val root = pkg.split('.').take(2).joinToString(".")
        val sortedApp = appClasses.sortedWith(compareBy({ if (root.isNotEmpty() && it.name.startsWith(root)) 0 else 1 }, { it.name }))
        val classInfos = sortedApp.take(4000).map { c ->
            ClassInfo(c.name, c.superName, c.methods.filter { !it.startsWith("access$") }.take(60))
        }
        if (appClasses.isNotEmpty()) {
            val short = appClasses.count { it.name.substringAfterLast('.').length <= 2 }
            if (short * 100 / appClasses.size > 35) notes.add("Class names look obfuscated (R8/ProGuard): ~${short * 100 / appClasses.size}% have 1-2 letter names. Behaviour is inferred from API usage, strings and layouts rather than names.")
        }
        val libs = libCounts.entries.sortedByDescending { it.value }.map { LibInfo(it.key, it.value) }
        val apiHits = API_TABLE.indices.filter { apiCounts[it] > 0 }
            .map { ApiHit(API_TABLE[it].first, API_TABLE[it].second.removePrefix("L").replace('/', '.').replace(";->", "."), apiCounts[it]) }

        progress("Reading signing certificates…")
        val signers = signersOf(info)
        if (frameworks.isNotEmpty()) notes.add("Cross-platform runtime detected (${frameworks.joinToString()}): most app logic lives in its bundle/native code, not in DEX.")
        notes.add("All results are static observations of the shipped package; runtime behaviour is only known for what was captured in the Live tab.")

        return Report(
            apkPath = apk.absolutePath, fileName = displayName, sizeBytes = apk.length(), sha256 = sha, md5 = md5,
            packageName = pkg, label = label, versionName = versionName, versionCode = versionCode,
            minSdk = minSdk, targetSdk = targetSdk,
            permissions = m.perms.toList(), features = m.features, appFlags = m.flags,
            components = m.comps, manifestXml = manifestXml,
            layouts = layouts, widgets = widgets,
            totalClasses = dexClasses.size, dexCount = dexEntries.size, classes = classInfos,
            libs = libs, strings = allStrings.toList(),
            urls = urls.toList(), emails = emails.toList(), ips = ips.toList(), secrets = secrets.toList(),
            apiHits = apiHits, nativeLibs = nativeLibs, assets = assets,
            entries = entryInfo.take(6000), signers = signers, frameworks = frameworks, notes = notes
        )
    }

    // ------------------------------------------------------------------------------------------------------

    @Suppress("DEPRECATION")
    private fun versionCodeOf(pi: PackageInfo?): String {
        if (pi == null) return ""
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toString() else pi.versionCode.toString()
    }

    private fun isTypeNoise(s: String): Boolean {
        if (s.length > 3 && s[0] == 'L' && s.last() == ';' && s.indexOf('/') > 0 && s.indexOf(' ') < 0) return true
        return false
    }

    private fun dirOf(path: String): String = path.removePrefix("res/").substringBefore('/')

    private fun signingFlag(): Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES

    private fun resolveApk(f: File, notes: MutableList<String>): File {
        return ZipFile(f).use { z ->
            if (z.getEntry("AndroidManifest.xml") != null) {
                f
            } else {
                val apks = z.entries().toList().filter { !it.isDirectory && it.name.endsWith(".apk", true) }
                if (apks.isEmpty()) throw IllegalArgumentException("This file is not an APK and contains no APK inside it.")
                val pick = apks.firstOrNull { it.name.substringAfterLast('/').equals("base.apk", true) }
                    ?: apks.maxByOrNull { it.size }!!
                val out = File(ctx.cacheDir, "inner_base.apk")
                z.getInputStream(pick).use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                notes.add("Bundle detected: analysed inner ${pick.name} (${apks.size} APKs in bundle).")
                out
            }
        }
    }

    private fun hashes(f: File): Pair<String, String> {
        val s = MessageDigest.getInstance("SHA-256")
        val m = MessageDigest.getInstance("MD5")
        f.inputStream().use { i ->
            val buf = ByteArray(65536)
            while (true) {
                val n = i.read(buf)
                if (n < 0) break
                s.update(buf, 0, n); m.update(buf, 0, n)
            }
        }
        return hex(s.digest()) to hex(m.digest())
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun labelOf(ai: android.content.pm.ApplicationInfo?, res: Resources?, pkg: String): String {
        if (ai == null) return pkg
        try {
            if (res != null && ai.labelRes != 0) return res.getString(ai.labelRes)
        } catch (e: Throwable) { }
        return ai.nonLocalizedLabel?.toString() ?: pkg
    }

    private fun a(p: XmlResourceParser, name: String): String? {
        for (i in 0 until p.attributeCount) if (p.getAttributeName(i) == name) return p.getAttributeValue(i)
        return null
    }

    private fun full(n: String, pkg: String): String = when {
        n.startsWith(".") -> pkg + n
        !n.contains('.') -> "$pkg.$n"
        else -> n
    }

    private fun parseManifest(res: Resources, m: Manifest) {
        val p = res.assets.openXmlResourceParser("AndroidManifest.xml")
        try {
            var inComp = false
            var type = ""; var name = ""; var exp = ""; var perm = ""
            var filters = ArrayList<String>()
            var parts = ArrayList<String>()
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    when (p.name) {
                        "manifest" -> { m.pkg = a(p, "package") ?: ""; m.vName = a(p, "versionName") ?: ""; m.vCode = a(p, "versionCode") ?: "" }
                        "uses-sdk" -> { m.minSdk = a(p, "minSdkVersion") ?: ""; m.targetSdk = a(p, "targetSdkVersion") ?: "" }
                        "uses-permission", "uses-permission-sdk-23" -> { a(p, "name")?.let { m.perms.add(it) } }
                        "permission" -> { a(p, "name")?.let { m.perms.add("[declared] $it") } }
                        "uses-feature" -> {
                            val n = a(p, "name") ?: ("glEsVersion " + (a(p, "glEsVersion") ?: ""))
                            m.features.add(n + if (a(p, "required") == "false") " (optional)" else "")
                        }
                        "application" -> {
                            for (k in listOf("name", "debuggable", "allowBackup", "usesCleartextTraffic", "networkSecurityConfig", "largeHeap", "requestLegacyExternalStorage", "extractNativeLibs", "hasCode")) {
                                val v = a(p, k) ?: continue
                                m.flags.add("$k=" + (XmlDecoder.refName(v, res) ?: v))
                            }
                        }
                        "activity", "activity-alias", "service", "receiver", "provider" -> {
                            inComp = true
                            type = p.name
                            name = full(a(p, "name") ?: "?", m.pkg)
                            exp = a(p, "exported") ?: ""
                            perm = a(p, "permission") ?: ""
                            filters = ArrayList()
                        }
                        "intent-filter" -> parts = ArrayList()
                        "action" -> { a(p, "name")?.let { parts.add("action=$it") } }
                        "category" -> { a(p, "name")?.let { parts.add("cat=" + it.substringAfterLast('.')) } }
                        "data" -> {
                            val d = listOfNotNull(a(p, "scheme"), a(p, "host"), a(p, "path") ?: a(p, "pathPrefix") ?: a(p, "mimeType"))
                            parts.add("data=" + d.joinToString(":"))
                        }
                    }
                } else if (ev == XmlPullParser.END_TAG) {
                    when (p.name) {
                        "intent-filter" -> filters.add(parts.joinToString(", "))
                        "activity", "activity-alias", "service", "receiver", "provider" -> {
                            if (inComp) m.comps.add(ComponentInfo(type, name, exp, perm, filters))
                            inComp = false
                        }
                    }
                }
                ev = p.next()
            }
        } finally { p.close() }
    }

    private fun resolveText(v: String?, res: Resources): String {
        if (v == null) return ""
        if (!v.startsWith("@")) return v
        val id = v.substring(1).toIntOrNull(16) ?: return v
        return try { res.getString(id) } catch (e: Throwable) { XmlDecoder.refName(v, res) ?: v }
    }

    private fun scanLayout(path: String, p: XmlResourceParser, res: Resources, out: MutableList<WidgetInfo>) {
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                val tag = p.name ?: ""
                val short = tag.substringAfterLast('.')
                val onClick = a(p, "onClick")
                val clickable = a(p, "clickable") == "true"
                val custom = tag.contains('.') && !tag.startsWith("android.") && !tag.startsWith("androidx.") &&
                    !tag.startsWith("com.google.android.material")
                if (INTERESTING.contains(short) || short.endsWith("Button") || onClick != null || clickable || custom) {
                    val id = XmlDecoder.refName(a(p, "id"), res)?.removePrefix("@id/") ?: ""
                    val text = resolveText(a(p, "text") ?: a(p, "title"), res)
                    val extra = buildList {
                        a(p, "hint")?.let { add("hint=" + resolveText(it, res)) }
                        a(p, "contentDescription")?.let { add("desc=" + resolveText(it, res)) }
                        if (short == "fragment" || short == "FragmentContainerView") a(p, "name")?.let { add("fragment=$it") }
                        if (custom) add("custom-view")
                        a(p, "inputType")?.let { add("inputType=$it") }
                    }.joinToString("; ")
                    out.add(WidgetInfo(path, tag, id, text, onClick ?: "", extra))
                }
            }
            ev = p.next()
        }
    }

    private fun scanMenu(path: String, p: XmlResourceParser, res: Resources, out: MutableList<WidgetInfo>) {
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && p.name == "item") {
                val id = XmlDecoder.refName(a(p, "id"), res)?.removePrefix("@id/") ?: ""
                out.add(WidgetInfo(path, "menu-item", id, resolveText(a(p, "title"), res), "", a(p, "showAsAction")?.let { "showAsAction=$it" } ?: ""))
            }
            ev = p.next()
        }
    }

    private fun detectFrameworks(names: List<String>): List<String> {
        val out = ArrayList<String>()
        fun has(s: String) = names.any { it.contains(s) }
        if (has("libflutter.so") || has("assets/flutter_assets")) out.add("Flutter")
        if (has("index.android.bundle") || has("libreactnativejni.so") || has("libhermes.so")) out.add("React Native")
        if (has("libunity.so")) out.add("Unity")
        if (has("assets/www/")) out.add("Cordova/Ionic WebView")
        if (has("libmonodroid.so") || has("assemblies/")) out.add("Xamarin/.NET MAUI")
        if (has("libgodot_android.so")) out.add("Godot")
        if (has("libUE4.so")) out.add("Unreal Engine")
        return out
    }

    @Suppress("DEPRECATION")
    private fun signersOf(pi: PackageInfo?): List<String> {
        if (pi == null) return emptyList()
        return try {
            val sigs = if (Build.VERSION.SDK_INT >= 28) pi.signingInfo?.apkContentsSigners else pi.signatures
            (sigs ?: emptyArray()).map { s ->
                val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(s.toByteArray())) as X509Certificate
                val fp = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }
                "${cert.subjectX500Principal.name} | valid ${cert.notBefore} → ${cert.notAfter} | SHA-256 $fp"
            }
        } catch (e: Throwable) { emptyList() }
    }

    companion object {
        private val INTERESTING = setOf(
            "Button", "ImageButton", "MaterialButton", "ToggleButton", "RadioButton", "RadioGroup", "CheckBox", "Switch",
            "SwitchCompat", "SwitchMaterial", "EditText", "TextInputEditText", "AutoCompleteTextView", "Spinner", "SeekBar",
            "Slider", "FloatingActionButton", "ExtendedFloatingActionButton", "Chip", "TabLayout", "BottomNavigationView",
            "NavigationView", "Toolbar", "RecyclerView", "ListView", "GridView", "ViewPager", "ViewPager2", "WebView",
            "VideoView", "SurfaceView", "TextureView", "MapView", "fragment", "FragmentContainerView", "SearchView", "RatingBar"
        )

        private val LIBS = listOf(
            "okhttp3." to "OkHttp", "retrofit2." to "Retrofit", "com.squareup.moshi" to "Moshi", "com.google.gson" to "Gson",
            "com.fasterxml.jackson" to "Jackson", "io.reactivex" to "RxJava", "kotlinx.coroutines" to "Kotlin Coroutines",
            "androidx.compose" to "Jetpack Compose", "androidx.room" to "Room", "androidx.work" to "WorkManager",
            "androidx.navigation" to "Navigation", "androidx.lifecycle" to "Lifecycle/ViewModel", "androidx.appcompat" to "AppCompat",
            "androidx.recyclerview" to "RecyclerView", "com.google.android.material" to "Material Components",
            "com.google.firebase" to "Firebase", "com.google.android.gms" to "Google Play Services", "com.bumptech.glide" to "Glide",
            "com.squareup.picasso" to "Picasso", "coil." to "Coil", "dagger.hilt" to "Hilt", "dagger." to "Dagger", "org.koin" to "Koin",
            "io.flutter" to "Flutter", "com.facebook.react" to "React Native", "org.apache.cordova" to "Cordova",
            "com.unity3d" to "Unity", "org.tensorflow" to "TensorFlow Lite", "com.google.mlkit" to "ML Kit",
            "com.google.android.exoplayer2" to "ExoPlayer", "androidx.media3" to "Media3", "com.airbnb.lottie" to "Lottie",
            "com.appsflyer" to "AppsFlyer", "com.adjust" to "Adjust", "com.android.billingclient" to "Play Billing",
            "com.facebook." to "Facebook SDK", "io.sentry" to "Sentry", "org.greenrobot.eventbus" to "EventBus", "timber.log" to "Timber",
            "androidx." to "AndroidX (other)", "android." to "Android framework", "kotlin." to "Kotlin stdlib", "kotlinx." to "kotlinx (other)"
        )

        private val GENERIC = listOf(
            "java.", "javax.", "com.google.", "okio.", "org.jetbrains.", "org.intellij.", "org.apache.", "org.json.", "org.slf4j.",
            "org.xmlpull.", "com.squareup.", "com.android.", "dalvik.", "j$.", "sun.", "org.bouncycastle.", "org.conscrypt."
        )

        private val API_TABLE = listOf(
            "Network" to "Ljava/net/URL;->openConnection",
            "Network" to "Ljava/net/HttpURLConnection;->",
            "Network" to "Lokhttp3/OkHttpClient;->newCall",
            "Network" to "Lretrofit2/Retrofit",
            "Network" to "Ljava/net/Socket;-><init>",
            "Network" to "Landroid/webkit/WebView;->loadUrl",
            "WebView JS bridge" to "Landroid/webkit/WebView;->addJavascriptInterface",
            "WebView JS bridge" to "Landroid/webkit/WebSettings;->setJavaScriptEnabled",
            "SMS / Telephony" to "Landroid/telephony/SmsManager;->sendTextMessage",
            "SMS / Telephony" to "Landroid/telephony/TelephonyManager;->getDeviceId",
            "SMS / Telephony" to "Landroid/telephony/TelephonyManager;->getImei",
            "SMS / Telephony" to "Landroid/telephony/TelephonyManager;->getLine1Number",
            "SMS / Telephony" to "Landroid/telephony/TelephonyManager;->getSubscriberId",
            "Location" to "Landroid/location/LocationManager;->requestLocationUpdates",
            "Location" to "Lcom/google/android/gms/location/FusedLocationProviderClient;->",
            "Camera" to "Landroid/hardware/camera2/CameraManager;->openCamera",
            "Camera" to "Landroid/hardware/Camera;->open",
            "Camera" to "Landroidx/camera/",
            "Audio / Speech" to "Landroid/media/AudioRecord;-><init>",
            "Audio / Speech" to "Landroid/media/MediaRecorder;->start",
            "Audio / Speech" to "Landroid/media/MediaPlayer;->start",
            "Audio / Speech" to "Landroid/speech/SpeechRecognizer;->",
            "Audio / Speech" to "Landroid/speech/tts/TextToSpeech;->speak",
            "Storage" to "Landroid/content/SharedPreferences;->",
            "Storage" to "Landroid/database/sqlite/SQLiteDatabase;->",
            "Storage" to "Landroidx/room/",
            "Storage" to "Landroid/os/Environment;->getExternalStorageDirectory",
            "Storage" to "Landroid/provider/MediaStore;->",
            "Contacts / Calendar" to "Landroid/provider/ContactsContract",
            "Contacts / Calendar" to "Landroid/provider/CalendarContract",
            "Contacts / Calendar" to "Landroid/provider/CallLog",
            "Crypto" to "Ljavax/crypto/Cipher;->getInstance",
            "Crypto" to "Ljava/security/MessageDigest;->getInstance",
            "Crypto" to "Landroid/security/keystore/",
            "Background work" to "Landroid/app/AlarmManager;->set",
            "Background work" to "Landroidx/work/WorkManager;",
            "Background work" to "Landroid/app/job/JobScheduler;->schedule",
            "Background work" to "Landroid/app/Service;->startForeground",
            "Background work" to "Landroid/app/NotificationManager;->notify",
            "Hardware" to "Landroid/hardware/SensorManager;->registerListener",
            "Hardware" to "Landroid/bluetooth/BluetoothAdapter;",
            "Hardware" to "Landroid/net/wifi/WifiManager;",
            "Hardware" to "Landroid/nfc/NfcAdapter",
            "Dynamic code / native" to "Ldalvik/system/DexClassLoader;-><init>",
            "Dynamic code / native" to "Ldalvik/system/PathClassLoader;-><init>",
            "Dynamic code / native" to "Ljava/lang/reflect/Method;->invoke",
            "Dynamic code / native" to "Ljava/lang/Runtime;->exec",
            "Dynamic code / native" to "Ljava/lang/System;->loadLibrary",
            "Privileged" to "Landroid/accessibilityservice/",
            "Privileged" to "Landroid/app/admin/DevicePolicyManager",
            "Privileged" to "Landroid/view/WindowManager;->addView",
            "Privileged" to "Landroid/content/pm/PackageInstaller",
            "Privileged" to "Landroid/content/pm/PackageManager;->getInstalledPackages",
            "Clipboard" to "Landroid/content/ClipboardManager;->",
            "Biometric / auth" to "Landroidx/biometric/",
            "Biometric / auth" to "Landroid/hardware/fingerprint",
            "UI events" to "Landroid/view/View;->setOnClickListener",
            "UI events" to "Landroid/widget/Toast;->makeText",
            "UI events" to "Landroid/app/AlertDialog"
        )
    }
}
