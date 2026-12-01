package dev.afkscreen

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip

/**
 * One slim toolbar for the viewer: navigation keys on the left, the common display controls on the
 * right, everything else in the overflow menu. It never scrolls sideways or clips at the screen edge.
 */
@Composable
internal fun ViewerToolbar(
    fullScreen: Boolean,
    runningAppCount: Int,
    canRestart: Boolean,
    onKey: (Int) -> Unit,
    onRotate: () -> Unit,
    onToggleFullScreen: () -> Unit,
    onReturnHome: () -> Unit,
    onToggleKeyboard: () -> Unit,
    onApps: () -> Unit,
    onScreenshot: () -> Unit,
    onRestart: () -> Unit,
    onStop: () -> Unit,
    screenDimmed: Boolean = false,
    onToggleScreenDimmed: () -> Unit = {},
    modifier: Modifier = Modifier,
    onHideControls: (() -> Unit)? = null,
    translucent: Boolean = false,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(AfkRadii.medium))
            .background(scheme.surfaceContainerHigh.copy(alpha = if (translucent) 0.96f else 1f))
            .padding(horizontal = AfkSpacing.x1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AfkIconButton(R.drawable.ic_nav_back, "Back", { onKey(KeyEvent.KEYCODE_BACK) })
        AfkIconButton(R.drawable.ic_nav_home, "Home", { onKey(KeyEvent.KEYCODE_HOME) })
        AfkIconButton(R.drawable.ic_nav_recents, "Recents", { onKey(KeyEvent.KEYCODE_APP_SWITCH) })
        Spacer(Modifier.weight(1f))
        AfkIconButton(R.drawable.ic_keyboard, "Keyboard input", onToggleKeyboard)
        AfkIconButton(
            R.drawable.ic_fullscreen,
            if (fullScreen) "Exit full screen" else "Full screen",
            onToggleFullScreen,
        )
        AfkIconButton(
            R.drawable.ic_screen_dim,
            if (screenDimmed) "Screen dimmed; Volume Down restores it" else "Dim screen",
            onToggleScreenDimmed,
        )
        AfkIconButton(R.drawable.ic_home_dashboard, "PocketScreen home", onReturnHome)
        AfkMenuBox(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            anchor = { AfkIconButton(R.drawable.ic_more_vertical, "More controls", { menuOpen = true }) },
            menuContent = {
                DropdownMenuItem(
                    text = { Text("Apps ($runningAppCount)") },
                    onClick = {
                        menuOpen = false
                        onApps()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Rotate display") },
                    onClick = {
                        menuOpen = false
                        onRotate()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            if (screenDimmed) {
                                "Screen dimmed · Volume Down restores"
                            } else {
                                "Dim screen · Volume Down to restore"
                            },
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onToggleScreenDimmed()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Screenshot") },
                    onClick = {
                        menuOpen = false
                        onScreenshot()
                    },
                )
                if (canRestart) {
                    DropdownMenuItem(
                        text = { Text("Restart app") },
                        onClick = {
                            menuOpen = false
                            onRestart()
                        },
                    )
                }
                listOf(
                    "Arrow left" to KeyEvent.KEYCODE_DPAD_LEFT,
                    "Arrow right" to KeyEvent.KEYCODE_DPAD_RIGHT,
                    "Arrow up" to KeyEvent.KEYCODE_DPAD_UP,
                    "Arrow down" to KeyEvent.KEYCODE_DPAD_DOWN,
                ).forEach { (label, keyCode) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            menuOpen = false
                            onKey(keyCode)
                        },
                    )
                }
                if (onHideControls != null) {
                    DropdownMenuItem(
                        text = { Text("Hide controls") },
                        onClick = {
                            menuOpen = false
                            onHideControls()
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Stop session", color = scheme.error) },
                    onClick = {
                        menuOpen = false
                        onStop()
                    },
                )
            },
        )
    }
}
