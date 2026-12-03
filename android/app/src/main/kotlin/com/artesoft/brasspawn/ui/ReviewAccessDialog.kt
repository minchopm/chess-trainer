package com.artesoft.brasspawn.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.artesoft.brasspawn.online.ReviewSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ReviewAccessDialog(close: () -> Unit, opened: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    BrassDialog(onDismissRequest = close) {
        Panel {
            Body("Brass Pawn review access")
            if (ReviewSession.access != null) {
                ChipButton("End review session") { ReviewSession.close(); close() }
            } else {
                Body("Enter the review code from Google Play Console.")
                BasicTextField(code, { code = it.take(128); error = false },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Review code" },
                    enabled = !busy, singleLine = true, textStyle = TextStyle(color = Theatre.ivory),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation())
                if (error) Body("Access could not be verified. Check the code and your connection.")
                ChipButton("Continue", primary = true, enabled = !busy && code.isNotBlank(), busy = busy) {
                    busy = true
                    scope.launch {
                        try { ReviewSession.open(context, code.trim()); opened() }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = true }
                        finally { busy = false }
                    }
                }
            }
            ChipButton("Back", onClick = close)
        }
    }
}
