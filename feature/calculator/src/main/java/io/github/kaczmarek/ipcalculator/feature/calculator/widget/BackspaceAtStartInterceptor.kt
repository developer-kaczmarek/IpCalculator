package io.github.kaczmarek.ipcalculator.feature.calculator.widget

import android.os.Build
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import androidx.annotation.RequiresApi
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession

@OptIn(ExperimentalComposeUiApi::class)
internal class BackspaceAtStartInterceptor(
    private val onBackspace: () -> Unit,
) : PlatformTextInputInterceptor {

    override suspend fun interceptStartInputMethod(
        request: PlatformTextInputMethodRequest,
        nextHandler: PlatformTextInputSession,
    ): Nothing {
        val backspaceRequest = object : PlatformTextInputMethodRequest {
            override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                return BackspaceAtStartInputConnection(
                    target = request.createInputConnection(outAttributes),
                    onBackspace = onBackspace,
                )
            }
        }

        nextHandler.startInputMethod(backspaceRequest)
    }
}

private class BackspaceAtStartInputConnection(
    target: InputConnection,
    private val onBackspace: () -> Unit,
) : InputConnectionWrapper(target, false) {

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        if (beforeLength > 0 && isCursorAtStart()) {
            onBackspace()
        }

        return super.deleteSurroundingText(beforeLength, afterLength)
    }

    @RequiresApi(Build.VERSION_CODES.N)
    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        if (beforeLength > 0 && isCursorAtStart()) {
            onBackspace()
        }

        return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
    }

    private fun isCursorAtStart(): Boolean {
        return getTextBeforeCursor(1, 0).isNullOrEmpty() &&
                getSelectedText(0).isNullOrEmpty()
    }
}