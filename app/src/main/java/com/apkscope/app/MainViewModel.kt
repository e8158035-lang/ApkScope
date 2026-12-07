package com.apkscope.app

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.apkscope.app.analysis.ApkAnalyzer
import com.apkscope.app.analysis.Exporter
import com.apkscope.app.analysis.PromptBuilder
import com.apkscope.app.analysis.Report
import com.apkscope.app.live.LiveStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface UiState {
    data object Idle : UiState
    data class Working(val status: String) : UiState
    data class Done(val report: Report, val prompt: String) : UiState
    data class Failed(val message: String) : UiState
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    var state by mutableStateOf<UiState>(UiState.Idle)
        private set

    fun analyze(uri: Uri) {
        state = UiState.Working("Copying file…")
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val ctx = getApplication<Application>()
                var name = "target.apk"
                ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0 && c.moveToFirst()) name = c.getString(i) ?: name
                }
                val f = File(ctx.cacheDir, "target.bin")
                val input = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("Cannot open the selected file")
                input.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                LiveStore.clear()
                val r = ApkAnalyzer(ctx).analyze(f, name) { s -> state = UiState.Working(s) }
                state = UiState.Done(r, PromptBuilder.build(r, emptyList()))
            } catch (e: Throwable) {
                state = UiState.Failed(e.message ?: e.toString())
            }
        }
    }

    fun rebuildPrompt() {
        val s = state as? UiState.Done ?: return
        val live = LiveStore.events.toList()
        viewModelScope.launch(Dispatchers.Default) {
            val p = PromptBuilder.build(s.report, live)
            state = UiState.Done(s.report, p)
        }
    }

    fun promptFile(done: (File?) -> Unit) {
        val s = state as? UiState.Done ?: return
        viewModelScope.launch {
            val f = withContext(Dispatchers.IO) {
                try { Exporter.writePrompt(getApplication<Application>(), s.report, s.prompt) } catch (e: Throwable) { null }
            }
            done(f)
        }
    }

    fun export(full: Boolean, done: (File?) -> Unit) {
        val s = state as? UiState.Done ?: return
        val live = LiveStore.events.toList()
        viewModelScope.launch {
            val f = withContext(Dispatchers.IO) {
                try { Exporter.exportZip(getApplication<Application>(), s.report, s.prompt, live, full) } catch (e: Throwable) { null }
            }
            done(f)
        }
    }

    fun reset() { state = UiState.Idle }
}
