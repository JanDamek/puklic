package dev.puklic.ui.screens.palette

import dev.puklic.ui.components.keyboardFocusRing
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import dev.puklic.ui.components.consumeTaps
import dev.puklic.ui.components.dismissOnEscape
import dev.puklic.ui.components.dismissOnScrimTap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.puklic.domain.Channel
import dev.puklic.domain.Guild
import dev.puklic.domain.UserSummary
import dev.puklic.ui.resources.Res
import dev.puklic.ui.resources.palette_no_results
import dev.puklic.ui.resources.palette_search_placeholder
import org.jetbrains.compose.resources.stringResource

public data class KeyShortcut(val display: String)

public sealed interface CommandPaletteResult {
    public data class ChannelResult(val channel: Channel) : CommandPaletteResult
    public data class UserResult(val user: UserSummary) : CommandPaletteResult
    public data class GuildResult(val guild: Guild) : CommandPaletteResult
    public data class Command(val id: String, val label: String, val shortcut: KeyShortcut?) : CommandPaletteResult
}

public data class CommandPaletteState(
    val query: String = "",
    val results: List<CommandPaletteResult> = emptyList(),
    val selectedIndex: Int = 0,
)

@Composable
public fun CommandPaletteOverlay(
    isOpen: Boolean,
    state: CommandPaletteState,
    onQueryChange: (String) -> Unit,
    onSelect: (CommandPaletteResult) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!isOpen) return
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .dismissOnScrimTap(onDismiss)
            .dismissOnEscape(onDismiss),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .padding(top = 96.dp)
                .size(width = 640.dp, height = 480.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .consumeTaps()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = { Text(stringResource(Res.string.palette_search_placeholder)) },
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                singleLine = true,
            )
            if (state.results.isEmpty()) {
                Text(
                    stringResource(Res.string.palette_no_results),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.results.forEachIndexed { index, result ->
                    val highlighted = index == state.selectedIndex
                    Text(
                        text = describe(result),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (highlighted) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            )
                            .keyboardFocusRing().selectable(
                                selected = highlighted,
                                role = Role.Button,
                                onClick = { onSelect(result) },
                            )
                            .padding(8.dp),
                    )
                }
            }
        }
    }
}

private fun describe(result: CommandPaletteResult): String = when (result) {
    is CommandPaletteResult.ChannelResult -> "# ${result.channel.name.orEmpty()}"
    is CommandPaletteResult.UserResult -> "@ ${result.user.globalName ?: result.user.username}"
    is CommandPaletteResult.GuildResult -> "👥 ${result.guild.name}"
    is CommandPaletteResult.Command -> "⚡ ${result.label}"
}
