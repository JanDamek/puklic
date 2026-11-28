package dev.puklic.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import dev.puklic.ids.ChannelId
import dev.puklic.ids.UserId
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.puklic.domain.EmojiRef
import dev.puklic.domain.MentionTarget
import dev.puklic.domain.RichTextBlock
import dev.puklic.domain.RichTextDocument
import dev.puklic.domain.RichTextInline
import dev.puklic.domain.TextStyle
import dev.puklic.chatparser.CodeHighlighter
import dev.puklic.chatparser.CodeTokenKind
import dev.puklic.ui.LocalAppRouter
import dev.puklic.ui.resolvers.EmojiDisplay
import dev.puklic.ui.resolvers.LocalEmojiResolver
import dev.puklic.ui.resolvers.LocalMentionResolver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import dev.puklic.ui.resources.Res
import dev.puklic.ui.resources.message_mention_fallback_channel
import dev.puklic.ui.resources.message_mention_fallback_role
import dev.puklic.ui.resources.message_mention_fallback_user
import org.jetbrains.compose.resources.stringResource

private val EmojiSize = 22.dp

/**
 * Renders a [RichTextDocument] per `docs/02_domain/richtext-ast.md`.
 *
 * Inline runs that map to a Compose `SpanStyle` (bold/italic/underline/strikethrough,
 * inline-code, plain-text mentions, timestamps, unicode emoji, links) are flattened into
 * a single `AnnotatedString` per paragraph. Inline runs that require Compose nodes
 * (custom CDN emoji images) split the paragraph into a horizontal `Row` of sub-runs.
 */
@Composable
public fun RichTextView(
    document: RichTextDocument,
    @Suppress("UnusedParameter") onLinkClick: (String) -> Unit,
    @Suppress("UnusedParameter") onMentionClick: (MentionTarget) -> Unit,
    modifier: Modifier = Modifier,
    onChannelClick: ((ChannelId) -> Unit)? = null,
    onUserClick: ((UserId) -> Unit)? = null,
) {
    Column(modifier = modifier) {
        document.blocks.forEach { block -> RenderBlock(block, onChannelClick, onUserClick) }
    }
}

@Composable
private fun RenderBlock(
    block: RichTextBlock,
    onChannelClick: ((ChannelId) -> Unit)? = null,
    onUserClick: ((UserId) -> Unit)? = null,
) {
    when (block) {
        is RichTextBlock.Paragraph -> InlineRow(block.runs, onChannelClick = onChannelClick, onUserClick = onUserClick)
        is RichTextBlock.Heading -> InlineRow(
            block.runs,
            baseStyle = when (block.level) {
                1 -> SpanStyle(fontWeight = FontWeight.Bold, fontSize = MaterialTheme.typography.titleLarge.fontSize)
                2 -> SpanStyle(fontWeight = FontWeight.Bold, fontSize = MaterialTheme.typography.titleMedium.fontSize)
                else -> SpanStyle(fontWeight = FontWeight.Bold, fontSize = MaterialTheme.typography.titleSmall.fontSize)
            },
            onChannelClick = onChannelClick,
            onUserClick = onUserClick,
        )
        is RichTextBlock.CodeBlock -> {
            Text(
                text = buildHighlightedCode(block.language, block.content),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(vertical = 2.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        is RichTextBlock.Quote -> Column(
            modifier = Modifier.padding(start = 8.dp),
        ) { block.content.forEach { RenderBlock(it, onChannelClick, onUserClick) } }
        is RichTextBlock.List -> Column {
            block.items.forEachIndexed { idx, item ->
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = if (block.ordered) "${idx + 1}. " else "• ",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Column { item.content.forEach { RenderBlock(it, onChannelClick, onUserClick) } }
                }
            }
        }
        is RichTextBlock.ListItem -> Column {
            block.content.forEach { RenderBlock(it, onChannelClick, onUserClick) }
        }
    }
}

/**
 * Renders a flat list of inlines, breaking into segments where a custom-emoji image needs
 * to flow inline with text. All text-only segments are merged into one `AnnotatedString`.
 */
@Composable
private fun InlineRow(
    runs: List<RichTextInline>,
    baseStyle: SpanStyle = SpanStyle(),
    onChannelClick: ((ChannelId) -> Unit)? = null,
    onUserClick: ((UserId) -> Unit)? = null,
) {
    val resolvedMentions = resolveMentionLabels(runs)
    val segments = segmentInlines(runs)
    if (segments.size == 1 && segments.single() is InlineSegment.TextRun) {
        val seg = segments.single() as InlineSegment.TextRun
        Text(
            text = buildSegmentText(seg.runs, baseStyle, resolvedMentions, onChannelClick, onUserClick),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        segments.forEach { seg ->
            when (seg) {
                is InlineSegment.TextRun -> Text(
                    text = buildSegmentText(seg.runs, baseStyle, resolvedMentions, onChannelClick, onUserClick),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                is InlineSegment.CustomEmoji -> CustomEmojiInline(seg.ref)
                is InlineSegment.SpoilerSeg -> SpoilerInline(
                    seg.index, seg.content, baseStyle, resolvedMentions, onChannelClick, onUserClick,
                )
            }
        }
    }
}

@Composable
private fun SpoilerInline(
    @Suppress("UnusedParameter") index: Int,
    content: List<RichTextInline>,
    baseStyle: SpanStyle,
    labels: MentionLabels,
    onChannelClick: ((ChannelId) -> Unit)? = null,
    onUserClick: ((UserId) -> Unit)? = null,
) {
    var revealed by remember { mutableStateOf(false) }
    val hiddenBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    val revealedBg = MaterialTheme.colorScheme.surfaceVariant
    val text = buildSegmentText(content, baseStyle, labels, onChannelClick, onUserClick)
    val mod = Modifier
        .clip(RoundedCornerShape(3.dp))
        .background(if (revealed) revealedBg else hiddenBg)
        .keyboardFocusRing().clickable(role = Role.Button) { revealed = true }
        .padding(horizontal = 3.dp)
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (revealed) MaterialTheme.colorScheme.onSurface else hiddenBg,
        modifier = mod,
    )
}

@Composable
private fun CustomEmojiInline(ref: EmojiRef.Custom) {
    val resolver = LocalEmojiResolver.current
    val display = resolver.resolve(ref)
    val url = (display as? EmojiDisplay.Custom)?.url ?: EmojiCdnUrl.build(ref)
    AsyncImage(
        model = url,
        contentDescription = ":${ref.name}:",
        modifier = Modifier.size(EmojiSize).clip(RoundedCornerShape(2.dp)),
    )
}

private sealed interface InlineSegment {
    data class TextRun(val runs: List<RichTextInline>) : InlineSegment
    data class CustomEmoji(val ref: EmojiRef.Custom) : InlineSegment
    data class SpoilerSeg(val index: Int, val content: List<RichTextInline>) : InlineSegment
}

private fun segmentInlines(runs: List<RichTextInline>): List<InlineSegment> {
    val out = mutableListOf<InlineSegment>()
    val buf = mutableListOf<RichTextInline>()
    var spoilerIdx = 0
    fun flush() {
        if (buf.isNotEmpty()) {
            out.add(InlineSegment.TextRun(buf.toList()))
            buf.clear()
        }
    }
    runs.forEach { run ->
        val customEmoji = (run as? RichTextInline.Emoji)?.ref as? EmojiRef.Custom
        when {
            customEmoji != null -> {
                flush()
                out.add(InlineSegment.CustomEmoji(customEmoji))
            }
            run is RichTextInline.Spoiler -> {
                flush()
                out.add(InlineSegment.SpoilerSeg(spoilerIdx++, run.content))
            }
            else -> buf.add(run)
        }
    }
    flush()
    return out
}

/**
 * Pre-resolves user / role / channel mention display labels synchronously so the
 * AnnotatedString builder (non-suspending) can pick them up. We collect once via
 * `collectAsState` — when the upstream `Flow` updates (e.g. nickname change), the
 * composable recomposes and produces a fresh AnnotatedString.
 */
@Composable
private fun resolveMentionLabels(runs: List<RichTextInline>): MentionLabels {
    val resolver = LocalMentionResolver.current
    val targets = flattenMentions(runs)
    val userIds = targets.filterIsInstance<MentionTarget.User>().map { it.id }.distinct()
    val roleIds = targets.filterIsInstance<MentionTarget.Role>().map { it.id }.distinct()
    val channelIds = targets.filterIsInstance<MentionTarget.Channel>().map { it.id }.distinct()

    val users = mutableMapOf<Long, String>()
    for (id in userIds) {
        val state = resolver.resolveUser(id).collectAsState(initial = null)
        val u = state.value
        if (u != null) users[id.value] = u.globalName ?: u.username
    }

    val roleLabels = mutableMapOf<Long, String>()
    val roleColors = mutableMapOf<Long, Int>()
    for (id in roleIds) {
        val state = resolver.resolveRole(id).collectAsState(initial = null)
        val r = state.value
        if (r != null) {
            roleLabels[id.value] = r.name
            r.colorArgb?.let { roleColors[id.value] = it }
        }
    }

    val channels = mutableMapOf<Long, String>()
    for (id in channelIds) {
        val state = resolver.resolveChannel(id).collectAsState(initial = null)
        val name = state.value?.name
        if (name != null) channels[id.value] = name
    }

    return MentionLabels(
        users = users,
        roles = roleLabels,
        roleColors = roleColors,
        channels = channels,
        timestamps = resolveTimestampLabels(runs),
        fallbacks = MentionFallbacks(
            user = stringResource(Res.string.message_mention_fallback_user),
            role = stringResource(Res.string.message_mention_fallback_role),
            channel = stringResource(Res.string.message_mention_fallback_channel),
        ),
    )
}

@Composable
private fun resolveTimestampLabels(runs: List<RichTextInline>): Map<RichTextInline.Timestamp, String> =
    flattenTimestamps(runs).distinct().associateWith { TimestampFormat.discord(it.instant, it.style) }

private data class MentionLabels(
    val users: Map<Long, String>,
    val roles: Map<Long, String>,
    val roleColors: Map<Long, Int>,
    val channels: Map<Long, String>,
    val timestamps: Map<RichTextInline.Timestamp, String>,
    val fallbacks: MentionFallbacks,
)

private data class MentionFallbacks(val user: String, val role: String, val channel: String)

private fun flattenTimestamps(runs: List<RichTextInline>): List<RichTextInline.Timestamp> =
    runs.flatMap { run ->
        when (run) {
            is RichTextInline.Timestamp -> listOf(run)
            is RichTextInline.Link -> flattenTimestamps(run.display)
            is RichTextInline.Spoiler -> flattenTimestamps(run.content)
            else -> emptyList()
        }
    }

private fun flattenMentions(runs: List<RichTextInline>): List<MentionTarget> {
    val out = mutableListOf<MentionTarget>()
    runs.forEach { run ->
        when (run) {
            is RichTextInline.Mention -> out.add(run.target)
            is RichTextInline.Link -> out.addAll(flattenMentions(run.display))
            is RichTextInline.Spoiler -> out.addAll(flattenMentions(run.content))
            else -> Unit
        }
    }
    return out
}

@Composable
private fun buildSegmentText(
    runs: List<RichTextInline>,
    baseStyle: SpanStyle,
    labels: MentionLabels,
    onChannelClick: ((ChannelId) -> Unit)? = null,
    onUserClick: ((UserId) -> Unit)? = null,
): AnnotatedString {
    val mentionBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    val mentionFg = MaterialTheme.colorScheme.primary
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val spoilerBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    val appRouter = LocalAppRouter.current
    val onUrlClick: (String) -> Unit = { url -> appRouter.open(url) }
    return buildAnnotatedString {
        withStyle(baseStyle) {
            appendInlines(
                runs, labels, mentionBg, mentionFg, linkColor, codeBg, spoilerBg,
                onChannelClick, onUserClick, onUrlClick,
            )
        }
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod", "LongMethod")
private fun androidx.compose.ui.text.AnnotatedString.Builder.appendInlines(
    runs: List<RichTextInline>,
    labels: MentionLabels,
    mentionBg: Color,
    mentionFg: Color,
    linkColor: Color,
    codeBg: Color,
    spoilerBg: Color,
    onChannelClick: ((ChannelId) -> Unit)? = null,
    onUserClick: ((UserId) -> Unit)? = null,
    onUrlClick: ((String) -> Unit)? = null,
) {
    val linkStyles = TextLinkStyles(
        style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
    )
    val mentionLinkStyles = TextLinkStyles(
        style = SpanStyle(background = mentionBg, color = mentionFg, fontWeight = FontWeight.Medium),
    )
    runs.forEach { run ->
        when (run) {
            is RichTextInline.Text -> withStyle(run.styles.toSpanStyle()) { append(run.content) }
            is RichTextInline.InlineCode -> withStyle(
                SpanStyle(
                    background = codeBg,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                ),
            ) { append(run.content) }
            is RichTextInline.Link -> {
                val listener = onUrlClick?.let { cb ->
                    androidx.compose.ui.text.LinkInteractionListener { cb(run.url) }
                }
                withLink(
                    LinkAnnotation.Url(
                        url = run.url,
                        styles = linkStyles,
                        linkInteractionListener = listener,
                    ),
                ) {
                    if (run.display.isEmpty()) append(run.url)
                    else appendInlines(
                        run.display, labels, mentionBg, mentionFg, linkColor, codeBg, spoilerBg,
                        onChannelClick, onUserClick, onUrlClick,
                    )
                }
            }
            is RichTextInline.Mention -> {
                val target = run.target
                val label = renderMention(target, labels)
                val click: (() -> Unit)? = when (target) {
                    is MentionTarget.Channel -> onChannelClick?.let { cb -> { cb(target.id) } }
                    is MentionTarget.User -> onUserClick?.let { cb -> { cb(target.id) } }
                    else -> null
                }
                if (click != null) {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "mention",
                            styles = mentionLinkStyles,
                            linkInteractionListener = { click() },
                        ),
                    ) { append(label) }
                } else {
                    withStyle(
                        SpanStyle(background = mentionBg, color = mentionFg, fontWeight = FontWeight.Medium),
                    ) { append(label) }
                }
            }
            is RichTextInline.Emoji -> when (val ref = run.ref) {
                is EmojiRef.Unicode -> append(ref.codepoint)
                is EmojiRef.Custom -> append(":${ref.name}:") // fallback when segmenter inlines text-only
            }
            is RichTextInline.Spoiler -> withStyle(SpanStyle(background = spoilerBg, color = spoilerBg)) {
                appendInlines(
                    run.content, labels, mentionBg, mentionFg, linkColor, codeBg, spoilerBg,
                    onChannelClick, onUserClick, onUrlClick,
                )
            }
            is RichTextInline.Timestamp -> withStyle(
                SpanStyle(background = codeBg, fontWeight = FontWeight.Medium),
            ) { append(labels.timestamps[run].orEmpty()) }
            is RichTextInline.LineBreak -> append('\n')
        }
    }
}

private fun renderMention(target: MentionTarget, labels: MentionLabels): String = when (target) {
    is MentionTarget.User -> "@${labels.users[target.id.value] ?: labels.fallbacks.user}"
    is MentionTarget.Role -> "@${labels.roles[target.id.value] ?: labels.fallbacks.role}"
    is MentionTarget.Channel -> "#${labels.channels[target.id.value] ?: labels.fallbacks.channel}"
    MentionTarget.Everyone -> "@everyone"
    MentionTarget.Here -> "@here"
}

private fun Set<TextStyle>.toSpanStyle(): SpanStyle {
    var weight: FontWeight? = null
    var style: FontStyle? = null
    var decoration: TextDecoration? = null
    if (TextStyle.BOLD in this) weight = FontWeight.Bold
    if (TextStyle.ITALIC in this) style = FontStyle.Italic
    val decorations = buildList {
        if (TextStyle.UNDERLINE in this@toSpanStyle) add(TextDecoration.Underline)
        if (TextStyle.STRIKETHROUGH in this@toSpanStyle) add(TextDecoration.LineThrough)
    }
    if (decorations.isNotEmpty()) decoration = TextDecoration.combine(decorations)
    return SpanStyle(fontWeight = weight, fontStyle = style, textDecoration = decoration)
}

// Suppress unused warning for explicit fallback `flowOf` import retention.
@Suppress("unused")
private val placeholderFlow: Flow<Nothing?> = flowOf(null)

/**
 * Dark-theme palette for fenced code-block syntax highlighting. Tuned to be
 * legible on Material 3 `surfaceVariant`. See `CodeHighlighter` for token kinds.
 */
private data class CodeColors(
    val keyword: Color,
    val type: Color,
    val string: Color,
    val number: Color,
    val comment: Color,
    val function: Color,
    val literal: Color,
    val punctuation: Color,
    val plain: Color,
)

@Composable
private fun defaultCodeColors(): CodeColors = CodeColors(
    keyword = Color(0xFFCC7832),     // orange
    type = Color(0xFFA9B7C6),        // muted blue-grey
    string = Color(0xFF6A8759),      // green
    number = Color(0xFF6897BB),      // blue
    comment = Color(0xFF808080),     // grey
    function = Color(0xFFFFC66D),    // amber
    literal = Color(0xFFCC7832),     // orange (same as keyword family)
    punctuation = MaterialTheme.colorScheme.onSurface,
    plain = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun buildHighlightedCode(language: String?, source: String): AnnotatedString {
    val palette = defaultCodeColors()
    val tokens = CodeHighlighter.tokenize(language, source)
    if (tokens.isEmpty()) {
        // No grammar match or empty source → plain text.
        return AnnotatedString(source)
    }
    return buildAnnotatedString {
        var cursor = 0
        tokens.forEach { tok ->
            if (tok.start > cursor) {
                withStyle(SpanStyle(color = palette.plain)) {
                    append(source.substring(cursor, tok.start))
                }
            }
            val color = when (tok.kind) {
                CodeTokenKind.Keyword -> palette.keyword
                CodeTokenKind.Type -> palette.type
                CodeTokenKind.String -> palette.string
                CodeTokenKind.Number -> palette.number
                CodeTokenKind.Comment -> palette.comment
                CodeTokenKind.Function -> palette.function
                CodeTokenKind.Literal -> palette.literal
                CodeTokenKind.Punctuation -> palette.punctuation
                CodeTokenKind.Plain -> palette.plain
            }
            val italic = tok.kind == CodeTokenKind.Comment
            withStyle(
                SpanStyle(
                    color = color,
                    fontStyle = if (italic) FontStyle.Italic else null,
                ),
            ) {
                append(source.substring(tok.start, tok.end))
            }
            cursor = tok.end
        }
        if (cursor < source.length) {
            withStyle(SpanStyle(color = palette.plain)) {
                append(source.substring(cursor))
            }
        }
    }
}
