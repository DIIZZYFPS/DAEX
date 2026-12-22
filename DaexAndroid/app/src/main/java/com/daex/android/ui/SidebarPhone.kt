package com.daex.android.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.data.Conversation
import com.daex.android.ui.components.ConfirmDialog
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.ChatViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** This phone's conversations: searched on the phone, and never put into a chat by themselves. */
@Composable
internal fun PhoneChats(chatViewModel: ChatViewModel, onClose: () -> Unit) {
    val conversations by chatViewModel.conversations.collectAsState()
    val current by chatViewModel.currentConversationId.collectAsState()
    val found by chatViewModel.conversationSearchResults.collectAsState()
    var query by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<Conversation?>(null) }
    LaunchedEffect(query) { chatViewModel.searchConversations(query) }

    val sections = remember(conversations, found) {
        found?.let { listOf("found" to it) } ?: byDay(conversations, LocalDate.now(), ZoneId.systemDefault())
    }
    Column {
        NewChatRow(onClick = {
            chatViewModel.clearMessages()
            onClose()
        })
        SearchField(query, "search chats") { query = it }
        LazyColumn(modifier = Modifier.weight(1f)) {
            sections.forEach { (label, chats) ->
                if (chats.isNotEmpty()) item(key = label) { SectionLabel(label, Modifier.padding(horizontal = 12.dp)) }
                items(chats, key = { it.id }) { chat ->
                    PhoneChatRow(
                        modifier = Modifier.animateItem(),
                        chat = chat,
                        here = chat.id == current,
                        onOpen = {
                            chatViewModel.selectConversation(chat.id)
                            onClose()
                        },
                        onDelete = { deleting = chat }
                    )
                }
            }
            if (sections.all { it.second.isEmpty() }) {
                item { SidebarNote(if (found != null) "no chat mentions that" else "chats on this phone show here") }
            }
        }
    }
    deleting?.let { chat ->
        ConfirmDialog(
            visible = true,
            title = "delete this chat?",
            message = "“${chat.title}” is deleted from this phone. This can't be undone.",
            confirmLabel = "delete",
            onConfirm = { chatViewModel.deleteConversation(chat.id) },
            onDismiss = { deleting = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhoneChatRow(
    chat: Conversation,
    here: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tones = DaexTheme.colors.tones
    var menu by remember { mutableStateOf(false) }
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .sidebarRow(here)
            .combinedClickable(
                onClick = onOpen,
                onLongClickLabel = "more",
                onLongClick = { menu = true }
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        BasicText(
            text = chat.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = DaexTheme.typography.body1.copy(color = if (here) tones.white else tones.body, fontSize = 15.sp)
        )
        DropdownMenu(menu, { menu = false }, Modifier.background(DaexTheme.colors.surface)) {
            DropdownMenuItem(
                text = {
                    BasicText("delete", style = DaexTheme.typography.body1.copy(color = DaexTheme.colors.error))
                },
                onClick = {
                    menu = false
                    onDelete()
                }
            )
        }
    }
}

private const val DAYS_IN_WEEK = 7L

/** Conversations (latest first) under when they were started. */
internal fun byDay(chats: List<Conversation>, today: LocalDate, zone: ZoneId): List<Pair<String, List<Conversation>>> {
    val groups = chats.groupBy { chat ->
        val day = Instant.ofEpochMilli(chat.createdAt).atZone(zone).toLocalDate()
        when {
            !day.isBefore(today) -> "today"
            day == today.minusDays(1) -> "yesterday"
            day.isAfter(today.minusDays(DAYS_IN_WEEK)) -> "this week"
            else -> "older"
        }
    }
    return listOf("today", "yesterday", "this week", "older").mapNotNull { label -> groups[label]?.let { label to it } }
}
