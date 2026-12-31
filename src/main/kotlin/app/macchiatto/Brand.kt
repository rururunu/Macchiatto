package app.macchiatto

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.*
import org.jetbrains.skia.svg.SVGDOM
import org.jetbrains.skia.svg.SVGLength
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path

/** One upstream SVG serves the full wordmark, the native window and Windows packaging. */
internal object Brand {
    const val red = 0xffdc2626.toInt()
    private val source by lazy {
        requireNotNull(javaClass.getResourceAsStream("/brand/MQTT-Macchiatto-Logo.svg")).use { it.readBytes() }
    }

    // Coordinates in the upstream 1536 × 1024 viewBox. Exclude the lettering at small icon sizes.
    private val full = Rect.makeXYWH(208f, 228f, 1260f, 486f)
    private val cup = Rect.makeXYWH(139f, 157f, 626f, 626f)
    val ratio get() = full.width / full.height

    private fun render(size: Int, icon: Boolean): Image {
        val frame = if (icon) cup else full
        val scale = size / frame.height
        val width = kotlin.math.round(frame.width * scale).toInt()
        Surface.makeRasterN32Premul(width, size).use { surface ->
            val canvas = surface.canvas
            canvas.clear(Color.TRANSPARENT)
            canvas.save()
            canvas.scale(scale, scale)
            canvas.translate(-frame.left, -frame.top)
            if (icon) canvas.clipRect(Rect.makeLTRB(205f, 220f, 700f, 730f))
            Data.makeFromBytes(source).use { data ->
                SVGDOM(data).use { svg ->
                    val root = requireNotNull(svg.root)
                    root.width = SVGLength(1536f)
                    root.height = SVGLength(1024f)
                    svg.render(canvas)
                }
            }
            canvas.restore()
            if (icon) Paint().use { paint ->
                paint.blendMode = BlendMode.SRC_IN
                paint.color = Color.WHITE
                canvas.drawPaint(paint)
                paint.blendMode = BlendMode.DST_OVER
                paint.color = red
                paint.isAntiAlias = true
                val side = size.toFloat()
                canvas.drawRRect(RRect.makeXYWH(0f, 0f, side, side, side * .24f), paint)
            }
            return surface.makeImageSnapshot()
        }
    }

    fun iconPainter() = render(256, true).use { BitmapPainter(it.toComposeImageBitmap()) }
    val wordmark by lazy { render(162, false).use { it.toComposeImageBitmap() } }

    /** jpackage expects a Windows ICO directory followed by one image per size. */
    @JvmStatic fun main(args: Array<String>) {
        val sizes = listOf(16, 20, 24, 32, 40, 48, 64, 128, 256)
        val images = sizes.map { size ->
            render(size, true).use { requireNotNull(it.encodeToData(EncodedImageFormat.PNG)).use { data -> data.bytes } }
        }
        var offset = 6 + 16 * images.size
        val buf = ByteBuffer.allocate(offset + images.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0).putShort(1).putShort(images.size.toShort())
        images.forEachIndexed { index, bytes ->
            val side = sizes[index].toByte() // 256 is encoded as 0 in ICO.
            buf.put(side).put(side).putShort(0).putShort(1).putShort(32).putInt(bytes.size).putInt(offset)
            offset += bytes.size
        }
        images.forEach { buf.put(it) }
        Files.write(Path.of(args.single()), buf.array())
    }
}

@Composable
internal fun BrandLogo(modifier: Modifier) {
    val painter = remember { BitmapPainter(Brand.wordmark, filterQuality = FilterQuality.High) }
    Image(painter, "MQTT Macchiatto", modifier.aspectRatio(Brand.ratio),
        colorFilter = ColorFilter.tint(if (ink.dark) androidx.compose.ui.graphics.Color(0xffff8585)
            else androidx.compose.ui.graphics.Color(Brand.red)))
}
