package com.daex.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.ui.components.Group
import com.daex.android.ui.components.ListRow
import com.daex.android.ui.components.LitDot
import com.daex.android.ui.components.SectionLabel
import com.daex.android.ui.components.WordButton
import com.daex.android.ui.theme.DaexTheme

@Suppress("FunctionNaming", "LongParameterList", "LongMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentLibraryModal(
    visible: Boolean,
    onClose: () -> Unit,
    uploadedFiles: List<String>,
    attachedFiles: List<String>,
    onToggleAttachment: (String) -> Unit,
    onDeleteFromLibrary: (String) -> Unit,
    onUploadNew: () -> Unit,
    onAttachPhoto: (() -> Unit)? = null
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
            SectionLabel("documents", Modifier.padding(top = 0.dp))
            BasicText(
                text = if (uploadedFiles.isEmpty()) {
                    "No documents yet. Upload a PDF or text file to search it in this chat."
                } else {
                    "Tap a document to attach or detach it for this chat."
                },
                style = DaexTheme.typography.body2.copy(color = tones.tool, lineHeight = 20.sp),
                modifier = Modifier.padding(start = 4.dp, bottom = 14.dp)
            )
            if (uploadedFiles.isNotEmpty()) {
                Group {
                    uploadedFiles.forEach { fileName ->
                        val isAttached = attachedFiles.contains(fileName)
                        ListRow(
                            title = fileName,
                            about = if (isAttached) "attached to this chat" else "in library",
                            modifier = Modifier.clickable(role = Role.Button) { onToggleAttachment(fileName) }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LitDot(isAttached)
                                WordButton("remove", color = DaexTheme.colors.error) {
                                    onDeleteFromLibrary(fileName)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            if (onAttachPhoto != null) {
                WordButton(
                    text = "attach a photo",
                    modifier = Modifier.fillMaxWidth(),
                    strong = uploadedFiles.isEmpty(),
                    onClick = onAttachPhoto
                )
                Spacer(Modifier.height(8.dp))
            }
            WordButton(
                text = "upload a document",
                modifier = Modifier.fillMaxWidth(),
                strong = uploadedFiles.isEmpty() && onAttachPhoto == null,
                onClick = onUploadNew
            )
        }
    }
}
