package com.personal.offlinevocab.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * 自绘图标（ImageVector）：避免引入体积较大的 material-icons-extended 依赖。
 * 图标会被 Icon 的 tint 整体着色，这里填充黑色仅作为占位。
 */
internal object AppIcons {

    val VolumeUp: ImageVector by lazy { buildSpeakerIcon(off = false) }

    val VolumeOff: ImageVector by lazy { buildSpeakerIcon(off = true) }

    private fun buildSpeakerIcon(off: Boolean): ImageVector {
        val builder = ImageVector.Builder(
            name = if (off) "AppIcons.VolumeOff" else "AppIcons.VolumeUp",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
        // 扬声器主体
        builder.addPath(
            pathData = PathParser().parsePathString(SPEAKER_BODY).toNodes(),
            fill = SolidColor(Color.Black),
        )
        // 声波（开启）或静音斜杠（不可用）
        val extra = if (off) VOLUME_OFF_EXTRA else VOLUME_ON_EXTRA
        builder.addPath(
            pathData = PathParser().parsePathString(extra).toNodes(),
            fill = SolidColor(Color.Black),
        )
        return builder.build()
    }

    private const val SPEAKER_BODY = "M3,9v6h4l5,5V4L7,9H3z"
    private const val VOLUME_ON_EXTRA =
        "M16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.06c1.48,-0.74 2.5,-2.26 2.5,-4.03z" +
            "M14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z"
    private const val VOLUME_OFF_EXTRA =
        "M16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v2.21l2.45,2.45c0.03,-0.2 0.05,-0.41 0.05,-0.63z" +
            "M19,12c0,0.94 -0.2,1.82 -0.54,2.64l1.51,1.51C20.63,14.91 21,13.5 21,12c0,-4.28 -2.99,-7.86 -7,-8.77v2.06c2.89,0.86 5,3.54 5,6.71z" +
            "M4.27,3L3,4.27 7.73,9H3v6h4l5,5v-6.73l4.25,4.25c-0.67,0.52 -1.42,0.93 -2.25,1.18v2.06c1.38,-0.31 2.63,-0.95 3.69,-1.81L19.73,21 21,19.73l-9,-9L4.27,3z" +
            "M12,4L9.91,6.09 12,8.18V4z"
}
