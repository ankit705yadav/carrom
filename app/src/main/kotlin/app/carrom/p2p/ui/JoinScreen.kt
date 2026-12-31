package app.carrom.p2p.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Joining is one tap when the invite is on the clipboard. The text box is for
 * when it is not, for example when it was read out or typed across.
 *
 * [onJoin] is given whatever text was found and answers with a sentence
 * explaining why it could not be used, or null when the game has started.
 */
@Composable
fun JoinScreen(onJoin: (String) -> String?, onBack: () -> Unit) {
    val context = LocalContext.current
    var typed by rememberSaveable { mutableStateOf("") }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .felt()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        LinkButton("Back", onBack)
        Spacer(Modifier.height(12.dp))
        Text("Join a game", style = Type.Heading, color = Ink.Ivory)
        Spacer(Modifier.height(12.dp))
        Text(
            "Ask your friend to tap Create game and send you the invite. Tap the link in it and the game opens. " +
                "Beside them, point your phone's camera at the code on their screen.\n\n" +
                "If the link does nothing, copy the whole message and paste it here.",
            style = Type.Body,
            color = Ink.Quiet,
        )
        Spacer(Modifier.height(28.dp))
        MainButton("Paste invite", onClick = {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
            problem = if (text.isNullOrBlank()) {
                "There is nothing copied yet. Copy the invite message, then tap Paste invite."
            } else {
                onJoin(text)
            }
        })
        val shown = problem
        if (shown != null) {
            Spacer(Modifier.height(14.dp))
            Text(shown, style = Type.Body, color = Ink.Marigold)
        }
        Spacer(Modifier.height(36.dp))
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text("Or type the invite here") },
            singleLine = false,
            maxLines = 4,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Ink.Ivory,
                unfocusedTextColor = Ink.Ivory,
                focusedBorderColor = Ink.Marigold,
                unfocusedBorderColor = Ink.Quiet,
                focusedLabelColor = Ink.Marigold,
                unfocusedLabelColor = Ink.Quiet,
                cursorColor = Ink.Marigold,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OtherButton("Join with this invite", onClick = { problem = onJoin(typed) }, enabled = typed.isNotBlank())
    }
}
