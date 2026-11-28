package dev.puklic.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.puklic.ui.resources.Res
import dev.puklic.ui.resources.a11y_collapsed
import dev.puklic.ui.resources.a11y_expanded
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.puklic.ui.theme.LocalPuklicSpacing

@Composable
public fun CategoryHeader(
    label: String,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalPuklicSpacing.current
    val stateText = stringResource(if (isExpanded) Res.string.a11y_expanded else Res.string.a11y_collapsed)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(24.dp)
            .keyboardFocusRing().clickable(role = Role.Button, onClick = onToggle)
            .semantics {
                heading()
                contentDescription = label
                stateDescription = stateText
            }
            .padding(horizontal = spacing.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = (if (isExpanded) "▾ " else "▸ ") + label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
