package net.umbranote.ui

import android.net.Uri
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import kotlinx.coroutines.launch

/**
 * Lets the keyboard put pictures into the text fields inside [content] (Gboard's or Samsung's
 * clipboard panel, image keyboards). The editor's text fields are the older `TextFieldValue` kind,
 * which tell the keyboard they take text only and turn pictures away. This wraps their keyboard
 * connection: it adds pictures to what the field says it accepts, and hands any picture the keyboard sends
 * to [onImage] (which must copy it: the read permission ends once it returns).
 */
@Composable
fun AcceptKeyboardImages(onImage: suspend (Uri) -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onImage)
    val interceptor = remember {
        object : PlatformTextInputInterceptor {
            override suspend fun interceptStartInputMethod(
                request: PlatformTextInputMethodRequest,
                nextHandler: PlatformTextInputSession,
            ): Nothing = nextHandler.startInputMethod(object : PlatformTextInputMethodRequest {
                override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                    val ic = request.createInputConnection(outAttributes)
                    EditorInfoCompat.setContentMimeTypes(outAttributes, arrayOf("image/*"))
                    return InputConnectionCompat.createWrapper(ic, outAttributes) { info, flags, _ ->
                        val grant = flags and InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0
                        val ok = info.description.hasMimeType("image/*") &&
                            (!grant || runCatching { info.requestPermission() }.isSuccess)
                        if (ok) scope.launch {
                            try { latest(info.contentUri) } finally { if (grant) info.releasePermission() }
                        }
                        ok
                    }
                }
            })
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}
