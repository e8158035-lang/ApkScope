package com.apkscope.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.FileProvider
import com.apkscope.app.analysis.Report
import com.apkscope.app.ui.Actions
import com.apkscope.app.ui.AppRoot
import java.io.File

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.analyze(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK)
        )
        val actions = Actions(
            pick = { picker.launch(arrayOf("*/*")) },
            copy = { text ->
                try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("ApkScope prompt", text))
                    toast("Copied")
                } catch (e: Throwable) { toast("Too large to copy — use Share .md") }
            },
            sharePrompt = { vm.promptFile { f -> if (f != null) shareFile(f, "text/markdown") else toast("Could not create file") } },
            exportZip = { full ->
                toast(if (full) "Extracting everything…" else "Exporting…")
                vm.export(full) { f -> if (f != null) shareFile(f, "application/zip") else toast("Export failed") }
            },
            openAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            launch = { pkg ->
                val i = packageManager.getLaunchIntentForPackage(pkg)
                if (i != null) startActivity(i) else toast("App not installed — install it first")
            },
            install = { path -> installApk(path) },
            rebuild = { vm.rebuildPrompt(); toast("Prompt updated with live capture") }
        )
        setContent { AppRoot(vm, actions) }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun uriFor(f: File): Uri = FileProvider.getUriForFile(this, "$packageName.files", f)

    private fun shareFile(f: File, mime: String) {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uriFor(f))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(i, f.name))
    }

    private fun installApk(path: String) {
        try {
            val src = File(path)
            val copy = File(cacheDir, "install.apk")
            src.copyTo(copy, overwrite = true)
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uriFor(copy), "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(i)
        } catch (e: Throwable) { toast("Cannot install: ${e.message}") }
    }
}
