package com.apkscope.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apkscope.app.MainViewModel
import com.apkscope.app.R
import com.apkscope.app.UiState
import com.apkscope.app.analysis.Report
import com.apkscope.app.live.LiveStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Actions(
    val pick: () -> Unit,
    val copy: (String) -> Unit,
    val sharePrompt: () -> Unit,
    val exportZip: (Boolean) -> Unit,
    val openAccessibility: () -> Unit,
    val launch: (String) -> Unit,
    val install: (String) -> Unit,
    val rebuild: () -> Unit
)

@Composable
fun AppRoot(vm: MainViewModel, act: Actions) {
    ApkScopeTheme {
        Surface(color = Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
            val s = vm.state
            BackHandler(enabled = s is UiState.Done || s is UiState.Failed) { vm.reset() }
            Box(Modifier.fillMaxSize().systemBarsPadding()) {
                when (s) {
                    is UiState.Idle -> Home(act)
                    is UiState.Working -> Working(s.status)
                    is UiState.Failed -> Failed(s.message, act) { vm.reset() }
                    is UiState.Done -> ReportScreen(s.report, s.prompt, act)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ building blocks

@Composable
fun AppCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = CardBg,
        border = BorderStroke(1.dp, Line)
    ) { Box(Modifier.padding(16.dp)) { content() } }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Black)
    ) { Text(text, fontWeight = FontWeight.Bold) }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(46.dp),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Accent.copy(alpha = 0.6f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent)
    ) { Text(text, fontSize = 13.sp, maxLines = 1) }
}

@Composable
fun Tag(text: String, color: Color = Accent) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) { Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium) }
}

@Composable
fun Mono(text: String, color: Color = Color(0xFFD7D7E0)) {
    Text(text, color = color, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
}

@Composable
fun KV(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(k, color = Dim, fontSize = 12.sp, modifier = Modifier.width(96.dp))
        Text(v.ifBlank { "—" }, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
fun SectionTitle(t: String, count: Int? = null) {
    Row(Modifier.padding(top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        if (count != null) { Spacer(Modifier.width(8.dp)); Tag(count.toString(), Violet) }
    }
}

@Composable
fun SearchBox(value: String, onChange: (String) -> Unit, hint: String = "Search…") {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        placeholder = { Text(hint, color = Dim) },
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Accent, unfocusedBorderColor = Line,
            focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Accent
        )
    )
}

// ------------------------------------------------------------------ home / working / failed

@Composable
fun Home(act: Actions) {
    Column(
        Modifier.fillMaxSize().padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.size(112.dp).clip(RoundedCornerShape(30.dp)).background(Color(0xFF0B0B0E))
                .border(1.dp, Line, RoundedCornerShape(30.dp)),
            contentAlignment = Alignment.Center
        ) {
            Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(150.dp))
        }
        Spacer(Modifier.height(22.dp))
        Text("ApkScope", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
        Text("Android reverse-engineering lab", color = Dim, fontSize = 14.sp)
        Spacer(Modifier.height(28.dp))
        AppCard {
            Column {
                Text("Open any APK", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Real on-device analysis: manifest, permissions, screens, every button, DEX classes, strings, endpoints, native libs — then a full rebuild prompt, no API needed.",
                    color = Dim, fontSize = 13.sp, lineHeight = 18.sp
                )
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Choose APK / XAPK / APKS", Modifier.fillMaxWidth(), act.pick)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tag("Static analysis"); Tag("Live capture", Violet); Tag("Prompt builder")
        }
    }
}

@Composable
fun Working(status: String) {
    Column(Modifier.fillMaxSize().padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator(color = Accent, strokeWidth = 4.dp, modifier = Modifier.size(54.dp))
        Spacer(Modifier.height(22.dp))
        Text("Analysing…", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(status, color = Dim, fontSize = 13.sp)
    }
}

@Composable
fun Failed(msg: String, act: Actions, back: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        AppCard {
            Column {
                Text("Could not analyse this file", color = Danger, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.height(8.dp))
                Text(msg, color = Dim, fontSize = 13.sp)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("Back", Modifier.weight(1f), back)
                    PrimaryButton("Pick another", Modifier.weight(1f)) { back(); act.pick() }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ report

private val TABS = listOf("Overview", "Manifest", "UI", "Code", "Strings", "Files", "Live", "Prompt")

@Composable
fun ReportScreen(r: Report, prompt: String, act: Actions) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.label.ifBlank { r.packageName }, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, maxLines = 1)
                Text(r.packageName, color = Dim, fontSize = 12.sp, maxLines = 1)
            }
            Tag("v${r.versionName.ifBlank { "?" }}", Violet)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TABS.forEachIndexed { i, t ->
                val sel = i == tab
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (sel) Accent else CardBg2)
                        .clickable { tab = i }
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                ) { Text(t, color = if (sel) Black else Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> OverviewTab(r)
                1 -> ManifestTab(r)
                2 -> UiTab(r)
                3 -> CodeTab(r)
                4 -> StringsTab(r)
                5 -> FilesTab(r, act)
                6 -> LiveTab(r, act)
                else -> PromptTab(prompt)
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Copy prompt", Modifier.weight(1f)) { act.copy(prompt) }
            GhostButton("Share .md", Modifier.weight(1f)) { act.sharePrompt() }
            PrimaryButton("Export ZIP", Modifier.weight(1f)) { act.exportZip(false) }
        }
    }
}

@Composable
fun OverviewTab(r: Report) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            AppCard {
                Column {
                    KV("File", r.fileName); KV("Size", "${r.sizeBytes / 1024} KB")
                    KV("SHA-256", r.sha256); KV("MD5", r.md5)
                    KV("Version", "${r.versionName} (${r.versionCode})")
                    KV("SDK", "min ${r.minSdk.ifBlank { "?" }} · target ${r.targetSdk.ifBlank { "?" }}")
                }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tag("${r.permissions.size} permissions"); Tag("${r.components.size} components", Violet)
                Tag("${r.widgets.size} controls"); Tag("${r.totalClasses} classes", Violet)
                Tag("${r.urls.size} URLs"); Tag("${r.nativeLibs.size} native libs", Violet)
            }
        }
        if (r.frameworks.isNotEmpty()) item { AppCard { Column { SectionTitle("Runtime"); r.frameworks.forEach { Text("• $it") } } } }
        if (r.libs.isNotEmpty()) item {
            AppCard { Column { SectionTitle("Libraries", r.libs.size); r.libs.take(30).forEach { KV(it.name, "${it.classes} classes") } } }
        }
        if (r.appFlags.isNotEmpty()) item {
            AppCard {
                Column {
                    SectionTitle("Application flags")
                    r.appFlags.forEach {
                        val bad = it == "debuggable=true" || it == "usesCleartextTraffic=true" || it == "allowBackup=true"
                        Mono(it, if (bad) Warn else Color(0xFFD7D7E0))
                    }
                }
            }
        }
        if (r.signers.isNotEmpty()) item { AppCard { Column { SectionTitle("Signing"); r.signers.forEach { Mono(it) } } } }
        if (r.secrets.isNotEmpty()) item {
            AppCard { Column { SectionTitle("Secret-like values", r.secrets.size); r.secrets.take(20).forEach { Mono(it, Warn) } } }
        }
        item { AppCard { Column { SectionTitle("Notes"); r.notes.forEach { Text("• $it", color = Dim, fontSize = 12.sp, lineHeight = 17.sp) } } } }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

private val DANGEROUS = listOf("CAMERA", "RECORD_AUDIO", "LOCATION", "CONTACTS", "SMS", "CALL_", "PHONE_STATE", "STORAGE", "INSTALL_PACKAGES", "ACCESSIBILITY", "SYSTEM_ALERT", "MANAGE_EXTERNAL")

@Composable
fun ManifestTab(r: Report) {
    var showXml by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            AppCard {
                Column {
                    SectionTitle("Permissions", r.permissions.size)
                    r.permissions.forEach { p ->
                        val risky = DANGEROUS.any { p.contains(it) }
                        Mono(p.removePrefix("android.permission."), if (risky) Warn else Color(0xFFD7D7E0))
                    }
                }
            }
        }
        for (type in listOf("activity", "activity-alias", "service", "receiver", "provider")) {
            val list = r.components.filter { it.type == type }
            if (list.isEmpty()) continue
            item {
                AppCard {
                    Column {
                        SectionTitle(type + "s", list.size)
                        list.forEach { c ->
                            Spacer(Modifier.height(6.dp))
                            Text(c.name.substringAfterLast('.'), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Mono(c.name, Dim)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (c.exported == "true") Tag("exported", Warn)
                                if (c.permission.isNotBlank()) Tag("perm", Violet)
                            }
                            c.filters.filter { it.isNotBlank() }.forEach { Mono("↳ $it", Dim) }
                        }
                    }
                }
            }
        }
        item {
            GhostButton(if (showXml) "Hide decoded AndroidManifest.xml" else "Show decoded AndroidManifest.xml", Modifier.fillMaxWidth()) { showXml = !showXml }
        }
        if (showXml) {
            items(r.manifestXml.lines().chunked(40)) { chunk -> Mono(chunk.joinToString("\n")) }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
fun UiTab(r: Report) {
    val byFile = r.widgets.groupBy { it.file }
    var open by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(
                "${r.widgets.size} controls in ${byFile.size} layouts/menus. Tap a file to see its decoded XML.",
                color = Dim, fontSize = 12.sp
            )
        }
        if (byFile.isEmpty()) item { AppCard { Text("No layouts decoded (Compose/Flutter UI or unreadable resources).", color = Dim) } }
        for ((file, ws) in byFile) {
            item {
                AppCard {
                    Column {
                        Row(Modifier.fillMaxWidth().clickable { open = if (open == file) null else file }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(file.substringAfterLast('/'), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Mono(file, Dim)
                            }
                            Tag("${ws.size}")
                        }
                        Spacer(Modifier.height(6.dp))
                        ws.forEach { w ->
                            val line = buildString {
                                append(w.widget.substringAfterLast('.'))
                                if (w.id.isNotBlank()) append("  #${w.id}")
                                if (w.text.isNotBlank()) append("  “${w.text.take(60)}”")
                                if (w.onClick.isNotBlank()) append("  onClick→${w.onClick}")
                            }
                            Text(line, fontSize = 12.sp, lineHeight = 16.sp, color = if (w.onClick.isNotBlank() || w.widget.endsWith("Button")) Accent else Color.White)
                        }
                        if (open == file) {
                            Spacer(Modifier.height(8.dp)); HorizontalDivider(color = Line); Spacer(Modifier.height(8.dp))
                            Mono(r.layouts[file] ?: "")
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
fun CodeTab(r: Report) {
    var q by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    val list = remember(q, r) { if (q.isBlank()) r.classes.take(300) else r.classes.filter { it.name.contains(q, true) || it.methods.any { m -> m.contains(q, true) } }.take(300) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { SearchBox(q, { q = it }, "Search classes or methods") }
        if (r.apiHits.isNotEmpty() && q.isBlank()) item {
            AppCard {
                Column {
                    SectionTitle("API usage (what the app really calls)", r.apiHits.size)
                    r.apiHits.groupBy { it.category }.forEach { (cat, hits) ->
                        Spacer(Modifier.height(6.dp))
                        Text(cat, color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        hits.forEach { Mono("${it.api}  ×${it.count}") }
                    }
                }
            }
        }
        item { SectionTitle("App classes", r.classes.size) }
        items(list) { c ->
            AppCard(Modifier.clickable { open = if (open == c.name) null else c.name }) {
                Column {
                    Text(c.name.substringAfterLast('.'), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Mono(c.name, Dim)
                    if (c.superName.isNotBlank()) Mono("extends ${c.superName}", Dim)
                    Text("${c.methods.size} methods", color = Violet, fontSize = 11.sp)
                    if (open == c.name) { Spacer(Modifier.height(6.dp)); c.methods.forEach { Mono(it) } }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
fun StringsTab(r: Report) {
    var q by remember { mutableStateOf("") }
    val found = remember(q, r) { if (q.isBlank()) r.strings.take(400) else r.strings.filter { it.contains(q, true) }.take(400) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { SearchBox(q, { q = it }, "Search ${r.strings.size} strings") }
        if (q.isBlank()) {
            if (r.urls.isNotEmpty()) item { AppCard { Column { SectionTitle("URLs / endpoints", r.urls.size); r.urls.take(150).forEach { Mono(it) } } } }
            if (r.emails.isNotEmpty()) item { AppCard { Column { SectionTitle("Emails", r.emails.size); r.emails.forEach { Mono(it) } } } }
            if (r.ips.isNotEmpty()) item { AppCard { Column { SectionTitle("IP addresses", r.ips.size); r.ips.forEach { Mono(it) } } } }
            if (r.secrets.isNotEmpty()) item { AppCard { Column { SectionTitle("Secret-like", r.secrets.size); r.secrets.forEach { Mono(it, Warn) } } } }
        }
        item { SectionTitle("Strings", found.size) }
        items(found) { s -> Mono(s.take(300)); HorizontalDivider(color = Line) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
fun FilesTab(r: Report, act: Actions) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            AppCard {
                Column {
                    Text("Extract everything", fontWeight = FontWeight.Bold)
                    Text("ZIP with decoded manifest + layouts, all reports, the prompt, and every raw file (assets, libs, DEX, resources).", color = Dim, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton("Full extraction (ZIP)", Modifier.fillMaxWidth()) { act.exportZip(true) }
                }
            }
        }
        if (r.nativeLibs.isNotEmpty()) item { AppCard { Column { SectionTitle("Native libraries", r.nativeLibs.size); r.nativeLibs.take(100).forEach { Mono(it.removePrefix("lib/")) } } } }
        if (r.assets.isNotEmpty()) item { AppCard { Column { SectionTitle("Assets", r.assets.size); r.assets.take(150).forEach { Mono(it.removePrefix("assets/")) } } } }
        item {
            AppCard {
                Column {
                    SectionTitle("All archive entries", r.entries.size)
                    r.entries.take(200).forEach { Mono("${it.second}  ${it.first}") }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
fun LiveTab(r: Report, act: Actions) {
    var pkg by remember { mutableStateOf(LiveStore.targetPackage.ifBlank { r.packageName }) }
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            AppCard {
                Column {
                    Text("Live capture (real runtime)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Records the screens and taps of the app below while you use it. Stays on your device; typed text and passwords are never recorded.",
                        color = Dim, fontSize = 12.sp, lineHeight = 17.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    SearchBox(pkg, { pkg = it; LiveStore.targetPackage = it.trim() }, "Package to capture")
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tag(if (LiveStore.serviceConnected) "service ON" else "service OFF", if (LiveStore.serviceConnected) Accent else Danger)
                        Spacer(Modifier.weight(1f))
                        Text("Capture", color = Dim, fontSize = 13.sp)
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = LiveStore.capturing,
                            onCheckedChange = { LiveStore.targetPackage = pkg.trim(); LiveStore.capturing = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Black)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("1 · Enable service", Modifier.weight(1f), act.openAccessibility)
                        GhostButton("2 · Install", Modifier.weight(1f)) { act.install(r.apkPath) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("3 · Launch app", Modifier.weight(1f)) { LiveStore.targetPackage = pkg.trim(); LiveStore.capturing = true; act.launch(pkg.trim()) }
                        GhostButton("Add to prompt", Modifier.weight(1f), act.rebuild)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("In Accessibility settings open “ApkScope” and turn it on. Android may ask you to allow restricted settings first.", color = Dim, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
        }
        item { SectionTitle("Events", LiveStore.events.size) }
        items(LiveStore.events.reversed().take(300)) { e ->
            Row(verticalAlignment = Alignment.Top) {
                Text(fmt.format(Date(e.time)), color = Dim, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.width(8.dp))
                Tag(e.kind, if (e.kind == "SCREEN") Violet else Accent)
                Spacer(Modifier.width(8.dp))
                Text(e.target.ifBlank { e.screen }, fontSize = 12.sp, modifier = Modifier.weight(1f))
            }
        }
        if (LiveStore.screens.isNotEmpty()) {
            item { SectionTitle("Screen snapshots", LiveStore.screens.size) }
            for ((screen, nodes) in LiveStore.screens) {
                item {
                    AppCard {
                        Column {
                            Text(screen.substringAfterLast('.'), fontWeight = FontWeight.SemiBold)
                            Mono(screen, Dim)
                            Spacer(Modifier.height(4.dp))
                            nodes.forEach { Mono(it) }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
fun PromptTab(prompt: String) {
    val chunks = remember(prompt) { prompt.lines().chunked(30).map { it.joinToString("\n") } }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item { Tag("${prompt.lines().size} lines · built offline from real analysis") ; Spacer(Modifier.height(8.dp)) }
        items(chunks) { Text(it, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
