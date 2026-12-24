package nl.ergobuddy.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.ergobuddy.PickedFile
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.importing.ImportKind
import nl.ergobuddy.storage.importing.ImportReport
import nl.ergobuddy.storage.importing.SkipReason

enum class ImportError { UNREADABLE, INVALID, NOT_STORED }

sealed interface ImportUiState {
    data object Start : ImportUiState
    data object Busy : ImportUiState

    /** What importing would do. [profileDiffers]: the file has another profile than the phone, so the user may choose to replace it. */
    data class Preview(val fileName: String, val report: ImportReport.Imported, val replaceProfile: Boolean, val profileDiffers: Boolean) : ImportUiState

    data class Done(val report: ImportReport.Imported) : ImportUiState
    data class Failed(val error: ImportError, val detail: String? = null) : ImportUiState
}

/** The import screen: choose a file, see what would happen, then import. */
class ImportViewModel(private val data: AppData, private val onImported: () -> Unit) : ViewModel() {
    private val _state = MutableStateFlow<ImportUiState>(ImportUiState.Start)
    val state: StateFlow<ImportUiState> = _state.asStateFlow()
    private var json: String? = null
    private var fileName = ""

    fun fileChosen(file: PickedFile) {
        val text = file.text
        if (text == null) {
            _state.value = ImportUiState.Failed(ImportError.UNREADABLE)
            return
        }
        json = text
        fileName = file.name
        preview(replaceProfile = false)
    }

    fun setReplaceProfile(replace: Boolean) = preview(replace)

    private fun preview(replaceProfile: Boolean) = run {
        val report = data.previewImport(json!!, replaceProfile)
        _state.value = when (report) {
            is ImportReport.Rejected -> ImportUiState.Failed(ImportError.INVALID, report.reason)
            is ImportReport.Imported -> {
                val differs = replaceProfile && ImportKind.PROFILE in report.replaced ||
                    report.skipped.any { it.kind == ImportKind.PROFILE && it.reason == SkipReason.LOCAL_KEPT }
                ImportUiState.Preview(fileName, report, replaceProfile, differs)
            }
        }
    }

    fun confirm() {
        val preview = _state.value as? ImportUiState.Preview ?: return
        run {
            _state.value = when (val report = data.importJson(json!!, preview.replaceProfile)) {
                is ImportReport.Rejected -> ImportUiState.Failed(ImportError.INVALID, report.reason)
                is ImportReport.Imported -> ImportUiState.Done(report).also { json = null; onImported() }
            }
        }
    }

    fun reset() {
        json = null
        _state.value = ImportUiState.Start
    }

    private fun run(work: suspend () -> Unit) {
        _state.value = ImportUiState.Busy
        viewModelScope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.value = ImportUiState.Failed(ImportError.NOT_STORED)
            }
        }
    }
}
