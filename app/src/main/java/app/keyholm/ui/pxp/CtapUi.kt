package app.keyholm.ui.pxp

import app.keyholm.ctap.CtapNotice
import app.keyholm.ui.common.PromptRelay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class CtapUi {
    val prompts = PromptRelay()
    val choices = ChoiceRelay()
    private val _notice = MutableStateFlow<CtapNotice?>(null)
    val notice: StateFlow<CtapNotice?> = _notice.asStateFlow()

    // Keeps the first notice.
    fun report(notice: CtapNotice) {
        _notice.compareAndSet(null, notice)
    }

    fun clear() {
        _notice.value = null
    }
}
