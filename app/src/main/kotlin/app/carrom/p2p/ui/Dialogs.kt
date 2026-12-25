package app.carrom.p2p.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import carrom.core.net.Names

/** Asks what the player is called. [onDone] hears the name, or null if they backed out. */
@Composable
fun NameDialog(current: String?, onDone: (String?) -> Unit) {
    var typed by rememberSaveable { mutableStateOf(current.orEmpty()) }
    val fit = Names.clean(typed)
    val done = { if (fit.isNotEmpty()) onDone(fit) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        containerColor = Ink.Plum,
        titleContentColor = Ink.Ivory,
        textContentColor = Ink.Ivory,
        title = { Text("Your name", style = Type.Heading) },
        text = {
            Column {
                Text("Your friend sees it on their side of the table. Nobody else does.", style = Type.Body)
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it.take(Names.MAX) },
                    singleLine = true,
                    textStyle = Type.Name,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Ink.Ivory,
                        unfocusedTextColor = Ink.Ivory,
                        cursorColor = Ink.Marigold,
                        focusedBorderColor = Ink.Marigold,
                        unfocusedBorderColor = Ink.Ivory.copy(alpha = 0.7f),
                    ),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                )
            }
        },
        confirmButton = { LinkButton(if (fit.isEmpty()) "Type a name" else "Save name", onClick = done) },
        dismissButton = { LinkButton("Cancel", onClick = { onDone(null) }) },
    )
}
