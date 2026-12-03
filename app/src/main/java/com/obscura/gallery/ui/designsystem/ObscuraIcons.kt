package com.obscura.gallery.ui.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Cohesive Lucide-style open-source geometric vector icon set for Obscura.
 *
 * Uses a uniform 24x24 viewport, 1.85f stroke weight, and rounded caps/joins so primary
 * navigation, viewer chrome, and vault security indicators share consistent line weight.
 */
object ObscuraIcons {

    private val strokeBrush = SolidColor(Color.Black)

    private inline fun strokeIcon(
        name: String,
        strokeWidth: Float = 1.85f,
        autoMirror: Boolean = false,
        block: PathBuilder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = "Obscura.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror
    ).apply {
        path(
            fill = null,
            stroke = strokeBrush,
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            block()
        }
    }.build()

    private fun PathBuilder.roundedRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        r: Float
    ) {
        moveTo(left + r, top)
        lineTo(right - r, top)
        quadTo(right, top, right, top + r)
        lineTo(right, bottom - r)
        quadTo(right, bottom, right - r, bottom)
        lineTo(left + r, bottom)
        quadTo(left, bottom, left, bottom - r)
        lineTo(left, top + r)
        quadTo(left, top, left + r, top)
        close()
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        val k = r * 0.5522847f
        moveTo(cx, cy - r)
        curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
        curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
        curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
        curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r)
        close()
    }

    val Photos: ImageVector by lazy {
        strokeIcon("Photos") {
            roundedRect(3f, 3.5f, 21f, 20.5f, 3f)
            circle(8.5f, 8.5f, 1.4f)
            moveTo(20.5f, 16f)
            lineTo(15.5f, 11f)
            lineTo(7f, 19.5f)
        }
    }

    val Albums: ImageVector by lazy {
        strokeIcon("Albums") {
            roundedRect(3f, 3f, 10.5f, 10.5f, 2.2f)
            roundedRect(13.5f, 3f, 21f, 10.5f, 2.2f)
            roundedRect(3f, 13.5f, 10.5f, 21f, 2.2f)
            roundedRect(13.5f, 13.5f, 21f, 21f, 2.2f)
        }
    }

    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            circle(10.5f, 10.5f, 6.8f)
            moveTo(15.5f, 15.5f)
            lineTo(20.5f, 20.5f)
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("Settings") {
            // Three geometric adjustment tracks (minimal technical sliders)
            moveTo(4f, 6.5f)
            lineTo(13f, 6.5f)
            moveTo(17f, 6.5f)
            lineTo(20f, 6.5f)
            circle(15f, 6.5f, 2f)

            moveTo(4f, 12f)
            lineTo(7f, 12f)
            moveTo(11f, 12f)
            lineTo(20f, 12f)
            circle(9f, 12f, 2f)

            moveTo(4f, 17.5f)
            lineTo(12f, 17.5f)
            moveTo(16f, 17.5f)
            lineTo(20f, 17.5f)
            circle(14f, 17.5f, 2f)
        }
    }

    val Add: ImageVector by lazy {
        strokeIcon("Add", strokeWidth = 2.1f) {
            moveTo(12f, 5f)
            lineTo(12f, 19f)
            moveTo(5f, 12f)
            lineTo(19f, 12f)
        }
    }

    val Close: ImageVector by lazy {
        strokeIcon("Close", strokeWidth = 2f) {
            moveTo(6f, 6f)
            lineTo(18f, 18f)
            moveTo(18f, 6f)
            lineTo(6f, 18f)
        }
    }

    val ArrowBack: ImageVector by lazy {
        strokeIcon("ArrowBack", strokeWidth = 1.95f, autoMirror = true) {
            moveTo(19f, 12f)
            lineTo(5.5f, 12f)
            moveTo(11.5f, 6f)
            lineTo(5.5f, 12f)
            lineTo(11.5f, 18f)
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check", strokeWidth = 2.2f) {
            moveTo(5f, 12.5f)
            lineTo(9.8f, 17.2f)
            lineTo(19f, 7f)
        }
    }

    val Lock: ImageVector by lazy {
        strokeIcon("Lock") {
            roundedRect(4.5f, 10.5f, 19.5f, 21f, 2.5f)
            moveTo(7.5f, 10.5f)
            lineTo(7.5f, 7.5f)
            curveTo(7.5f, 4.9f, 9.5f, 3f, 12f, 3f)
            curveTo(14.5f, 3f, 16.5f, 4.9f, 16.5f, 7.5f)
            lineTo(16.5f, 10.5f)
            circle(12f, 15.5f, 1.1f)
        }
    }

    val Shield: ImageVector by lazy {
        strokeIcon("Shield") {
            moveTo(12f, 2.8f)
            lineTo(19.5f, 6f)
            lineTo(19.5f, 11.8f)
            curveTo(19.5f, 16.5f, 16.2f, 20f, 12f, 21.4f)
            curveTo(7.8f, 20f, 4.5f, 16.5f, 4.5f, 11.8f)
            lineTo(4.5f, 6f)
            close()
            moveTo(9f, 12.2f)
            lineTo(11.2f, 14.4f)
            lineTo(15.2f, 10f)
        }
    }

    val Camera: ImageVector by lazy {
        strokeIcon("Camera") {
            moveTo(3f, 8.5f)
            quadTo(3f, 6.5f, 5f, 6.5f)
            lineTo(7.8f, 6.5f)
            lineTo(9.4f, 4f)
            lineTo(14.6f, 4f)
            lineTo(16.2f, 6.5f)
            lineTo(19f, 6.5f)
            quadTo(21f, 6.5f, 21f, 8.5f)
            lineTo(21f, 18f)
            quadTo(21f, 20f, 19f, 20f)
            lineTo(5f, 20f)
            quadTo(3f, 20f, 3f, 18f)
            close()
            circle(12f, 13f, 3.4f)
        }
    }

    val Folder: ImageVector by lazy {
        strokeIcon("Folder") {
            moveTo(3f, 6.5f)
            quadTo(3f, 4.5f, 5f, 4.5f)
            lineTo(9.2f, 4.5f)
            lineTo(11.2f, 7f)
            lineTo(19f, 7f)
            quadTo(21f, 7f, 21f, 9f)
            lineTo(21f, 18f)
            quadTo(21f, 20f, 19f, 20f)
            lineTo(5f, 20f)
            quadTo(3f, 20f, 3f, 18f)
            close()
        }
    }

    val Sort: ImageVector by lazy {
        strokeIcon("Sort") {
            moveTo(4f, 7f)
            lineTo(20f, 7f)
            moveTo(7f, 12f)
            lineTo(17f, 12f)
            moveTo(10f, 17f)
            lineTo(14f, 17f)
        }
    }

    val Grid: ImageVector by lazy {
        strokeIcon("Grid") {
            roundedRect(3.5f, 3.5f, 10.2f, 10.2f, 2f)
            roundedRect(13.8f, 3.5f, 20.5f, 10.2f, 2f)
            roundedRect(3.5f, 13.8f, 10.2f, 20.5f, 2f)
            roundedRect(13.8f, 13.8f, 20.5f, 20.5f, 2f)
        }
    }

    val Trash: ImageVector by lazy {
        strokeIcon("Trash") {
            moveTo(4f, 6.5f)
            lineTo(20f, 6.5f)
            moveTo(9f, 6.5f)
            lineTo(9f, 4.3f)
            quadTo(9f, 3.5f, 10f, 3.5f)
            lineTo(14f, 3.5f)
            quadTo(15f, 3.5f, 15f, 4.3f)
            lineTo(15f, 6.5f)
            moveTo(6f, 6.5f)
            lineTo(7f, 19f)
            quadTo(7.1f, 20.5f, 8.8f, 20.5f)
            lineTo(15.2f, 20.5f)
            quadTo(16.9f, 20.5f, 17f, 19f)
            lineTo(18f, 6.5f)
            moveTo(10f, 10.5f)
            lineTo(10f, 16.5f)
            moveTo(14f, 10.5f)
            lineTo(14f, 16.5f)
        }
    }

    val HeartOutline: ImageVector by lazy {
        strokeIcon("HeartOutline") {
            moveTo(12f, 20.3f)
            curveTo(12f, 20.3f, 3.5f, 14.9f, 3.5f, 8.9f)
            curveTo(3.5f, 5.8f, 5.8f, 3.8f, 8.4f, 3.8f)
            curveTo(10.1f, 3.8f, 11.4f, 4.7f, 12f, 6f)
            curveTo(12.6f, 4.7f, 13.9f, 3.8f, 15.6f, 3.8f)
            curveTo(18.2f, 3.8f, 20.5f, 5.8f, 20.5f, 8.9f)
            curveTo(20.5f, 14.9f, 12f, 20.3f, 12f, 20.3f)
            close()
        }
    }

    val HeartFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "Obscura.HeartFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(fill = strokeBrush) {
                moveTo(12f, 20.5f)
                curveTo(12f, 20.5f, 3.3f, 15f, 3.3f, 8.9f)
                curveTo(3.3f, 5.7f, 5.7f, 3.6f, 8.4f, 3.6f)
                curveTo(10.1f, 3.6f, 11.4f, 4.5f, 12f, 5.8f)
                curveTo(12.6f, 4.5f, 13.9f, 3.6f, 15.6f, 3.6f)
                curveTo(18.3f, 3.6f, 20.7f, 5.7f, 20.7f, 8.9f)
                curveTo(20.7f, 15f, 12f, 20.5f, 12f, 20.5f)
                close()
            }
        }.build()
    }

    val Export: ImageVector by lazy {
        strokeIcon("Export") {
            moveTo(12f, 3.5f)
            lineTo(12f, 15f)
            moveTo(8f, 7.5f)
            lineTo(12f, 3.5f)
            lineTo(16f, 7.5f)
            moveTo(4.5f, 14.5f)
            lineTo(4.5f, 18.5f)
            quadTo(4.5f, 20.5f, 6.5f, 20.5f)
            lineTo(17.5f, 20.5f)
            quadTo(19.5f, 20.5f, 19.5f, 18.5f)
            lineTo(19.5f, 14.5f)
        }
    }

    val FolderMove: ImageVector by lazy {
        strokeIcon("FolderMove", autoMirror = true) {
            moveTo(3f, 6.5f)
            quadTo(3f, 4.5f, 5f, 4.5f)
            lineTo(9.2f, 4.5f)
            lineTo(11.2f, 7f)
            lineTo(19f, 7f)
            quadTo(21f, 7f, 21f, 9f)
            lineTo(21f, 18f)
            quadTo(21f, 20f, 19f, 20f)
            lineTo(5f, 20f)
            quadTo(3f, 20f, 3f, 18f)
            close()
            moveTo(9.5f, 13.5f)
            lineTo(15f, 13.5f)
            moveTo(12.8f, 11.2f)
            lineTo(15f, 13.5f)
            lineTo(12.8f, 15.8f)
        }
    }

    val SelectAll: ImageVector by lazy {
        strokeIcon("SelectAll") {
            roundedRect(3.5f, 3.5f, 20.5f, 20.5f, 3f)
            moveTo(8f, 12.2f)
            lineTo(10.8f, 15f)
            lineTo(16.2f, 9.2f)
        }
    }

    val MoreVert: ImageVector by lazy {
        strokeIcon("MoreVert") {
            circle(12f, 5.5f, 0.9f)
            circle(12f, 12f, 0.9f)
            circle(12f, 18.5f, 0.9f)
        }
    }

    val Edit: ImageVector by lazy {
        strokeIcon("Edit") {
            moveTo(16.5f, 3.8f)
            lineTo(20.2f, 7.5f)
            lineTo(8.2f, 19.5f)
            lineTo(3.8f, 20.2f)
            lineTo(4.5f, 15.8f)
            close()
            moveTo(14f, 6.3f)
            lineTo(17.7f, 10f)
        }
    }

    val Info: ImageVector by lazy {
        strokeIcon("Info") {
            circle(12f, 12f, 9f)
            moveTo(12f, 11f)
            lineTo(12f, 16.5f)
            circle(12f, 7.8f, 0.4f)
        }
    }
}
