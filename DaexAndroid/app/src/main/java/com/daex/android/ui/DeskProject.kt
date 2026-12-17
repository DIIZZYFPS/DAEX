package com.daex.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.desk.DeskHello
import com.daex.android.framework.desk.DeskProjects
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.theme.DesignTokens
import com.daex.android.ui.viewmodels.DeskViewModel

// The line above the Desk conversation: which project is open on the desktop, and a way to
// switch it. Switching is for everyone following (the TUI too), like asking a question.

/** The project line for a followed session, kept current from the view model. */
@Composable
internal fun DeskProjectLine(hello: DeskHello, deskViewModel: DeskViewModel) {
    val project by deskViewModel.project.collectAsState()
    ProjectLine(hello, project, deskViewModel::openProject)
}

@Composable
internal fun ProjectLine(hello: DeskHello, project: DeskProjects.State, onOpenProject: ((String?) -> Unit)?) {
    val tones = DaexTheme.colors.tones
    var choosing by rememberSaveable { mutableStateOf(false) }
    val canChoose = onOpenProject != null && project.supported && project.listed.isNotEmpty()
    val where = project.label?.let { "in $it" } ?: "no project open".takeIf { project.supported }
    val parts = listOfNotNull(where, DesignTokens.Words.READ_ONLY.takeIf { hello.readsOnly })
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        if (parts.isNotEmpty()) {
            BasicText(
                text = parts.joinToString(" · ") + if (canChoose) if (choosing) "  ‹" else "  ›" else "",
                style = DaexTheme.typography.mono.copy(color = tones.faint, fontSize = 10.sp),
                modifier = Modifier.clickable(enabled = canChoose) { choosing = !choosing }
            )
        }
        if (choosing && canChoose) {
            ProjectChoices(project) { name ->
                choosing = false
                if (name != project.open) onOpenProject?.invoke(name)
            }
        }
    }
}

@Composable
private fun ProjectChoices(project: DeskProjects.State, onChoose: (String?) -> Unit) {
    val tones = DaexTheme.colors.tones
    Column(modifier = Modifier.padding(top = 4.dp)) {
        project.listed.forEach { listed ->
            val open = listed.name == project.open
            BasicText(
                text = (if (open) "● " else "  ") + listed.name,
                style = DaexTheme.typography.mono.copy(color = if (open) tones.white else tones.soft, fontSize = 12.sp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onChoose(listed.name) }
                    .padding(vertical = 8.dp)
            )
        }
        if (project.open != null) {
            BasicText(
                text = "  no project",
                style = DaexTheme.typography.mono.copy(color = tones.dim, fontSize = 12.sp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onChoose(null) }
                    .padding(vertical = 8.dp)
            )
        }
    }
}
