package com.daex.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.daex.android.ui.components.HAIRLINE_DP
import com.daex.android.ui.components.Place
import com.daex.android.ui.components.hairline
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.viewmodels.ChatViewModel
import com.daex.android.ui.viewmodels.DeskViewModel
import kotlinx.coroutines.launch

private val SHEET = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)

/**
 * Both chats with the sidebar beside them: opened by the button, closed by a swipe, a
 * tap outside or back. It stays open while the place is switched. The other pages don't have it.
 */
@Composable
fun ChatDrawer(
    place: Place,
    chatViewModel: ChatViewModel,
    deskViewModel: DeskViewModel,
    onPlace: (Place) -> Unit,
    onOpenSavedPrompts: () -> Unit,
    onOpenEngines: () -> Unit,
    onOpenSettings: () -> Unit,
    /** Its own back handling has to wait while the sidebar is open: back closes that first. */
    content: @Composable (sidebarOpen: Boolean, openSidebar: () -> Unit) -> Unit
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val close: () -> Unit = { scope.launch { drawer.close() } }
    val leaveTo = { go: () -> Unit ->
        {
            close()
            go()
        }
    }
    // The keyboard would cover half of the list, and belongs to the chat underneath.
    LaunchedEffect(drawer.targetValue) { focus.clearFocus() }
    ModalNavigationDrawer(
        drawerState = drawer,
        // Until it is open, sideways goes between the phone and the desk.
        gesturesEnabled = drawer.isOpen,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        drawerContent = {
            ModalDrawerSheet(
                drawerShape = SHEET,
                modifier = Modifier.border(HAIRLINE_DP.dp, hairline(), SHEET),
                drawerContainerColor = DaexTheme.colors.surface,
                drawerTonalElevation = 0.dp,
                windowInsets = WindowInsets(0)
            ) {
                Sidebar(
                    place,
                    chatViewModel,
                    deskViewModel,
                    SidebarActions(
                        onPlace = onPlace,
                        onClose = close,
                        onOpenSavedPrompts = leaveTo(onOpenSavedPrompts),
                        onOpenEngines = leaveTo(onOpenEngines),
                        onOpenSettings = leaveTo(onOpenSettings)
                    )
                )
            }
        }
    ) {
        content(drawer.isOpen) { scope.launch { drawer.open() } }
        BackHandler(enabled = drawer.isOpen, onBack = close)
    }
}
