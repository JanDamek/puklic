# Accessibility

Non-visual accessibility of `:shared:compose-ui` (PUKLIC-136). This document records conventions that change what assistive technology announces and how the keyboard behaves, plus the visual accessibility changes approved by Jan (focus ring, control contrast, offline dot).

## Screen readers

Compose semantics are mapped to the platform accessibility tree:

| Platform | Screen reader | Bridge |
|---|---|---|
| Android | TalkBack | Compose `AccessibilityNodeInfo` provider |
| iOS / iPadOS / Mac App Store | VoiceOver | Compose iOS accessibility tree (`UIAccessibility`) |
| Linux / Windows / macOS desktop | Orca (AT-SPI), Narrator, VoiceOver | Compose Desktop accessibility bridge; coverage varies by OS, semantics stay the source of truth |

All texts spoken by assistive technology come from Compose resources ([`i18n.md`](i18n.md)); keys of this feature are prefixed `a11y_`.

## Icons and images

- **Informative** (the only way to convey meaning or the only content of a button): `contentDescription = stringResource(...)`. Examples: icon buttons in the composer, voice bar, user info row, `DaveLockIcon`, `DaveDowngradeBanner`.
- **Decorative** (next to text that already says the same, or ornament): `contentDescription = null`. Examples: person icon in `VoiceMemberRow`, tab icons and source-card icons in the screen share picker, the drop-down arrow in voice settings, embed author and footer icons, voice-channel glyph in `ChannelListItem` (the row description carries "voice channel"), guild icon in `GuildRailItem` (the row carries the guild name), custom emoji in a reaction chip (the chip carries the emoji name).
- Discord content images use the author-provided description, then title or file name. Embed thumbnails and images are announced only when they open a link.
- Never put a sentence fragment into a `contentDescription` that must be translated by concatenation; use one resource with arguments.

## Roles

| Element | Role |
|---|---|
| Guild rail item, DM home, channel row, DM row, settings category | `Tab` via `selectable` (selected state is announced) |
| Rail actions, attachments, embed links, reaction picker chip, category header, `DaveLockIcon` | `Button` via `clickable(role = ...)` |
| Reaction chip | `Checkbox` via `toggleable` (checked = you reacted) |
| Screen share source card | `RadioButton` via `selectable` |
| Audio device drop-down | `DropdownList` |

## State and structure

- Unread and mention counts are spoken as `stateDescription` ("Unread" / "Mentions: N") on `GuildRailItem`, `ChannelListItem` and DM rows; the badge visuals themselves are hidden from the tree to avoid double announcements.
- `CategoryHeader` is a heading with `stateDescription` "Expanded" / "Collapsed".
- Section titles ("Direct Messages", "Channels", "Settings") are headings.
- Avatars with presence expose the presence as `stateDescription` (Online, Idle, Do not disturb, Offline); the colored dot is hidden from the tree.
- Rows that read as one item merge descendants (`VoiceMemberRow`: name plus muted/deafened state).
- Mute / deafen buttons are labelled with their action ("Mute" / "Unmute"), which already states the current state.

## Live regions

`ConnectionStatusBanner` and voice status texts are polite live regions; `DaveDowngradeBanner` and the voice failure message are assertive, because the user must learn immediately that end-to-end encryption or the call was lost.

## Keyboard

| Key | Behavior |
|---|---|
| `Esc` | Closes `SettingsOverlay`, `CommandPaletteOverlay`, the attachment viewer and every `AlertDialog` / drop-down menu (platform dialog behavior) |
| `Tab` / `Shift+Tab` | Moves between focusable controls in reading order |
| `Enter` / `Space` | Activates the focused control |

- Overlays move keyboard focus into themselves when they open (settings: overlay root; command palette: search field).
- Scrim click handlers are pointer-only (`dismissOnScrimTap`) and panel blockers (`consumeTaps`) carry no semantics, so neither is focusable nor announced. Do not use `clickable(enabled = false)` for blocking: a `clickable` node merges all descendants into one accessibility node.
- Composer and attachment viewer key handling is unchanged.
- Every custom clickable uses `clickable`/`selectable`/`toggleable` with a role (focusable and keyboard-activatable). Do not add `pointerInput`-only tap handlers for actions.
- Helpers live in `components/Accessibility.kt`.

## Rules for new components

1. Every `Icon` / `Image` is either informative (localized description) or decorative (`null`), decided explicitly.
2. A custom click target uses a `Role`; selection and toggle state use `selectable` / `toggleable`, never only a color.
3. Badges and dots that repeat information are folded into the owning node's `stateDescription`.
4. A status that changes while the screen is visible is a live region.
5. Overlays handle `Esc` and request initial focus.

## Visual accessibility (approved by Jan, PUKLIC-136)

- **Keyboard focus ring:** `Modifier.keyboardFocusRing(shape)` in `components/Accessibility.kt` draws a 2 dp `primary` ring (7.25:1 on background) while the element is focused and the input mode is keyboard (`LocalInputModeManager`); mouse and touch focus are unchanged. Place it directly before `clickable` / `selectable` / `toggleable`, or on the modifier passed to a Material button, so it observes that node's focus. Applied to guild rail items, channel rows, category headers, reactions, attachments, embeds, emoji and user pickers, palette results, settings navigation, voice lock icon and the Composer buttons. Text fields keep the Material focused border.
- **Control contrast:** `colorScheme.outline` is `#6B7585` (3.8:1 on surface, 4.1:1 on background, meeting the 3:1 non-text guideline) and is used by Material controls only (text fields, outlined buttons, switch tracks). Dividers and panel separators use `outlineVariant`, which is unchanged, so no divider changed visually. No separate token was needed because nothing but controls reads `outline`.
- **Offline presence dot:** `presenceOffline` is `#7A8595` (4.7:1 on surface, 5.1:1 on background, still clearly grey against idle and online).
- **Accepted:** the overlay scrim no longer shows a ripple (non-visual change, scrim is pointer-only).

## Open items (not implemented)

- Reduced motion, high contrast theme and font scaling (Phase 5, see [`interactions.md`](interactions.md)).
- Focus restoration to the previously focused control after an overlay closes is not implemented (Compose does not restore it automatically).
