package com.daex.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.Message
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.ListRow
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.components.WordButton
import com.daex.android.ui.theme.DaexTheme

@Suppress("FunctionNaming")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedPromptLibraryModal(
    visible: Boolean,
    onClose: () -> Unit,
    pinnedMessages: List<Message>,
    onUsePrompt: (Message) -> Unit,
    onUnpin: (Message) -> Unit
) {
    if (!visible) return
    val tones = DaexTheme.colors.tones
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DaexTheme.colors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = tones.faint) }
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            SectionLabel("saved prompts", Modifier.padding(top = 0.dp))
            BasicText(
                text = if (pinnedMessages.isEmpty()) {
                    "No pinned messages yet. Tap “pin” on any message to save it here."
                } else {
                    "Tap a saved prompt to drop it into the input box."
                },
                style = DaexTheme.typography.body2.copy(color = tones.tool, lineHeight = 20.sp),
                modifier = Modifier.padding(start = 4.dp, bottom = 14.dp)
            )
            if (pinnedMessages.isNotEmpty()) {
                Group {
                    pinnedMessages.forEach { msg ->
                        val preview = msg.content.replace('\n', ' ').trim().take(PREVIEW_CHARS)
                        val who = if (msg.role == "user") "you" else "ICARUS"
                        ListRow(
                            title = preview,
                            about = who,
                            modifier = Modifier.clickable(role = Role.Button) { onUsePrompt(msg) }
                        ) {
                            WordButton("unpin", color = DaexTheme.colors.error) { onUnpin(msg) }
                        }
                    }
                }
            }
        }
    }
}

private const val PREVIEW_CHARS = 120
