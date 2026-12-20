package com.jarvis.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jarvis.ai.ChatMessage

@Composable
fun ChatScreen(messages: List<ChatMessage>, thinking: Boolean, onPhoto: (String) -> Unit, onSend: (String) -> Unit) {
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    // Scroll to the newest message.
    LaunchedEffect(messages.size, thinking) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex + if (thinking) 1 else 0)
    }

    Column(Modifier.fillMaxSize().imePadding().padding(16.dp)) {
        ScreenTitle("Chat")
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages) { Bubble(it) }
            if (thinking) item { Bubble(ChatMessage("Thinking...", fromUser = false)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Ask or command JARVIS") },
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                maxLines = 4
            )
            androidx.compose.material3.OutlinedButton(
                onClick = { onPhoto(draft); draft = "" },
                modifier = Modifier.padding(end = 6.dp)
            ) { Text("Photo") }
            Button(
                onClick = { onSend(draft); draft = "" },
                enabled = draft.isNotBlank()
            ) { Text("Send") }
        }
    }
}

@Composable
private fun Bubble(message: ChatMessage) {
    Box(
        Modifier.fillMaxWidth(),
        contentAlignment = if (message.fromUser) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Text(
            message.text,
            modifier = Modifier
                .widthIn(max = 280.dp)
                .background(
                    if (message.fromUser) JarvisBlue.copy(alpha = 0.3f) else CardColor,
                    RoundedCornerShape(16.dp)
                )
                .padding(12.dp)
        )
    }
}
