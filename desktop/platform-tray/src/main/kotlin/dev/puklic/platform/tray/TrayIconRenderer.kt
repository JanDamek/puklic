package dev.puklic.platform.tray

import dev.puklic.platform.TrayState
import dev.puklic.platform.TrayStatus
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** Which marker is drawn over the base icon. */
internal sealed interface TrayBadge {
    data object None : TrayBadge
    data object Disconnected : TrayBadge
    data object Error : TrayBadge
    data class Mentions(val count: Int) : TrayBadge
}

/** Square ARGB bitmap, one `Int` per pixel in `0xAARRGGBB` order. */
class TrayPixmap(val size: Int, val argb: IntArray) {
    /** Network byte order ARGB32 as required by the StatusNotifierItem `IconPixmap` property. */
    fun toArgbBytes(): ByteArray = ByteArray(argb.size * BYTES_PER_PIXEL).also { out ->
        argb.forEachIndexed { index, pixel ->
            out[index * BYTES_PER_PIXEL] = (pixel ushr ALPHA_SHIFT).toByte()
            out[index * BYTES_PER_PIXEL + 1] = (pixel ushr RED_SHIFT).toByte()
            out[index * BYTES_PER_PIXEL + 2] = (pixel ushr GREEN_SHIFT).toByte()
            out[index * BYTES_PER_PIXEL + 3] = pixel.toByte()
        }
    }

    private companion object {
        const val BYTES_PER_PIXEL = 4
        const val ALPHA_SHIFT = 24
        const val RED_SHIFT = 16
        const val GREEN_SHIFT = 8
    }
}

/**
 * Draws the four tray icon variants (connected, disconnected, unread mentions, error) from one small base PNG and
 * programmatic badges, so no per-state image resources are shipped. Pure Java2D plus a 3x5 pixel digit font; no
 * AWT font loading. Precedence when several conditions hold: error, unread mentions, disconnected, connected.
 */
object TrayIconRenderer {
    private const val BASE_ICON_RESOURCE = "icons/puklic-64.png"
    private const val BADGE_RADIUS_RATIO = 0.3
    private const val BADGE_MARGIN_RATIO = 0.02
    private const val PIXELS_PER_GLYPH_SCALE = 16
    private const val MAX_DISPLAYED_COUNT = 99
    private const val GLYPH_WIDTH = 3
    private const val GLYPH_HEIGHT = 5
    private const val GLYPH_GAP = 1
    private val orange = Color(0xF5, 0xA6, 0x23)
    private val red = Color(0xE5, 0x39, 0x3B)
    private val outline = Color(0, 0, 0, 0x99)
    private val digits = listOf(
        "111101101101111", "010110010010111", "111001111100111", "111001111001111", "101101111001001",
        "111100111001111", "111100111101111", "111001001001001", "111101111101111", "111101111001111",
    )

    private val baseIcon: BufferedImage by lazy {
        checkNotNull(TrayIconRenderer::class.java.classLoader.getResourceAsStream(BASE_ICON_RESOURCE)) {
            "Missing tray base icon $BASE_ICON_RESOURCE"
        }.use { checkNotNull(ImageIO.read(it)) { "Unreadable tray base icon $BASE_ICON_RESOURCE" } }
    }

    internal fun badgeFor(state: TrayState): TrayBadge = when {
        state.status == TrayStatus.Error -> TrayBadge.Error
        state.unreadMentions > 0 -> TrayBadge.Mentions(state.unreadMentions)
        state.status == TrayStatus.Disconnected -> TrayBadge.Disconnected
        else -> TrayBadge.None
    }

    fun render(state: TrayState, size: Int): TrayPixmap = renderImage(state, size).let { image ->
        TrayPixmap(size, image.getRGB(0, 0, size, size, null, 0, size))
    }

    fun renderPng(state: TrayState, size: Int): ByteArray = ByteArrayOutputStream().also { out ->
        ImageIO.write(renderImage(state, size), "png", out)
    }.toByteArray()

    fun renderImage(state: TrayState, size: Int): BufferedImage {
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.drawImage(baseIcon, 0, 0, size, size, null)
            drawBadge(g, badgeFor(state), size)
        } finally {
            g.dispose()
        }
        return image
    }

    private fun drawBadge(g: java.awt.Graphics2D, badge: TrayBadge, size: Int) {
        val radius = size * BADGE_RADIUS_RATIO
        val centerX = size - radius - size * BADGE_MARGIN_RATIO
        val centerY = centerX
        when (badge) {
            TrayBadge.None -> Unit
            TrayBadge.Disconnected -> drawDot(g, orange, centerX, centerY, radius * DOT_SHRINK)
            TrayBadge.Error -> drawErrorTriangle(g, centerX, centerY, radius, size)
            is TrayBadge.Mentions -> {
                drawDot(g, red, centerX, centerY, radius)
                drawCount(g, badge.count, centerX, centerY, size)
            }
        }
    }

    private const val DOT_SHRINK = 0.85

    private fun drawDot(g: java.awt.Graphics2D, fill: Color, cx: Double, cy: Double, r: Double) {
        g.color = outline
        g.fill(java.awt.geom.Ellipse2D.Double(cx - r - 1, cy - r - 1, 2 * r + 2, 2 * r + 2))
        g.color = fill
        g.fill(java.awt.geom.Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r))
    }

    private fun drawErrorTriangle(g: java.awt.Graphics2D, cx: Double, cy: Double, r: Double, size: Int) {
        val triangle = java.awt.geom.Path2D.Double().apply {
            moveTo(cx, cy - r)
            lineTo(cx + r, cy + r)
            lineTo(cx - r, cy + r)
            closePath()
        }
        g.color = outline
        g.stroke = java.awt.BasicStroke(2f)
        g.draw(triangle)
        g.color = red
        g.fill(triangle)
        g.color = Color.WHITE
        val unit = maxOf(1, size / PIXELS_PER_GLYPH_SCALE)
        val x = (cx - unit / 2.0).toInt()
        g.fillRect(x, (cy - r * EXCLAMATION_TOP).toInt(), unit, (r * EXCLAMATION_HEIGHT).toInt().coerceAtLeast(unit))
        g.fillRect(x, (cy + r * EXCLAMATION_DOT).toInt(), unit, unit)
    }

    private const val EXCLAMATION_TOP = 0.2
    private const val EXCLAMATION_HEIGHT = 0.85
    private const val EXCLAMATION_DOT = 0.55

    private fun drawCount(g: java.awt.Graphics2D, count: Int, cx: Double, cy: Double, size: Int) {
        val text = count.coerceAtMost(MAX_DISPLAYED_COUNT).toString()
        val scale = maxOf(1, size / PIXELS_PER_GLYPH_SCALE)
        val width = (text.length * GLYPH_WIDTH + (text.length - 1) * GLYPH_GAP) * scale
        val left = (cx - width / 2.0).toInt()
        val top = (cy - GLYPH_HEIGHT * scale / 2.0).toInt()
        g.color = Color.WHITE
        text.forEachIndexed { index, char ->
            val glyph = digits[char - '0']
            val originX = left + index * (GLYPH_WIDTH + GLYPH_GAP) * scale
            glyph.forEachIndexed { bit, cell ->
                if (cell == '1') {
                    g.fillRect(originX + (bit % GLYPH_WIDTH) * scale, top + (bit / GLYPH_WIDTH) * scale, scale, scale)
                }
            }
        }
    }
}
