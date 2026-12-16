package com.jarvis.ai.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.jarvis.ai.Confirm
import com.jarvis.ai.tools.Contact

/** Nothing is called or prepared until the user taps a name here. */
@Composable
fun ConfirmDialog(confirm: Confirm, onChoose: (Contact) -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (confirm.message == null) "Call karna hai?" else "WhatsApp kholna hai?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!confirm.message.isNullOrEmpty()) Text("Message: ${confirm.message}")
                Text("Sahi naam par tap karo:")
                confirm.choices.forEach { contact ->
                    OutlinedButton(onClick = { onChoose(contact) }, modifier = Modifier.fillMaxWidth()) {
                        Text("${contact.name}\n${contact.number}")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}
