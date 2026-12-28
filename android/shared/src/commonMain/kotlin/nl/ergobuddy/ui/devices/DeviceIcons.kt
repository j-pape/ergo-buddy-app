package nl.ergobuddy.ui.devices

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.dp

// Generated from designs/apparaten (variant B: a drawing per device type); 48 x 48, drawn on a soft tile. Do not edit by hand.
private fun ImageVector.Builder.shape(d: String, fill: Color? = null, stroke: Color? = null, width: Float = 0f, cap: StrokeCap = StrokeCap.Butt, join: StrokeJoin = StrokeJoin.Miter) {
    addPath(PathParser().parsePathString(d).toNodes(), fill = fill?.let { SolidColor(it) }, stroke = stroke?.let { SolidColor(it) }, strokeLineWidth = width, strokeLineCap = cap, strokeLineJoin = join)
}

internal object DeviceIcons {
    val General: ImageVector by lazy {
        ImageVector.Builder("General", 48.dp, 48.dp, 48f, 48f).apply {
            shape("M14 1h20a13 13 0 0 1 13 13v20a13 13 0 0 1 -13 13h-20a13 13 0 0 1 -13 -13v-20a13 13 0 0 1 13 -13z", fill = Color(0xFFE8F1FF))
            group(scaleX = 0.86f, scaleY = 0.86f, pivotX = 25.3f, pivotY = 23f, translationX = -1.3f, translationY = 1f) {
                shape("M5 37H37", stroke = Color(0xFF1F1B3A), width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M7 37v3M35 37v3", stroke = Color(0xFF1F1B3A), width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M16.2 31.5h5.6a2.2 2.2 0 0 1 2.2 2.2v0.1a2.2 2.2 0 0 1 -2.2 2.2h-5.6a2.2 2.2 0 0 1 -2.2 -2.2v-0.1a2.2 2.2 0 0 1 2.2 -2.2z", fill = Color(0xFFFFC84A), stroke = Color(0xFF1F1B3A), width = 2.2f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                shape("M30 34L34 31", stroke = Color(0xFF1F1B3A), width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M28 27a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", fill = Color(0xFFFF9A4A), stroke = Color(0xFF1F1B3A), width = 2.6f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                shape("M34.2 27a2.8 2.8 0 1 0 5.6 0a2.8 2.8 0 1 0 -5.6 0z", fill = Color(0xFF1F1B3A))
                shape("M15 25L33 27", stroke = Color(0xFF1F1B3A), width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M15 21h0a2 2 0 0 1 2 2v4a2 2 0 0 1 -2 2h0a2 2 0 0 1 -2 -2v-4a2 2 0 0 1 2 -2z", fill = Color(0xFFFF9A4A), stroke = Color(0xFF1F1B3A), width = 2f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
            }
            }.build()
    }

    val Pm5: ImageVector by lazy {
        ImageVector.Builder("Pm5", 48.dp, 48.dp, 48f, 48f).apply {
            shape("M14 1h20a13 13 0 0 1 13 13v20a13 13 0 0 1 -13 13h-20a13 13 0 0 1 -13 -13v-20a13 13 0 0 1 13 -13z", fill = Color(0xFFE8F1FF))
            group(scaleX = 0.86f, scaleY = 0.86f, pivotX = 25.3f, pivotY = 23f, translationX = -1.3f, translationY = 1f) {
                shape("M5 37H37", stroke = Color(0xFF1F1B3A), width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M7 37v3M35 37v3", stroke = Color(0xFF1F1B3A), width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M16.2 31.5h5.6a2.2 2.2 0 0 1 2.2 2.2v0.1a2.2 2.2 0 0 1 -2.2 2.2h-5.6a2.2 2.2 0 0 1 -2.2 -2.2v-0.1a2.2 2.2 0 0 1 2.2 -2.2z", fill = Color(0xFFFFC84A), stroke = Color(0xFF1F1B3A), width = 2.2f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                shape("M30 34L34 31", stroke = Color(0xFF1F1B3A), width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M28 29a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", fill = Color(0xFF8FCBFF), stroke = Color(0xFF1F1B3A), width = 2.6f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                shape("M37 20.500V37.500M28.500 29H45.500M31 23l12 12M43 23L31 35", stroke = Color(0xFF1F1B3A), width = 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M34.4 29a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0 -5.2 0z", fill = Color(0xFF1F1B3A))
                shape("M37 20V14", stroke = Color(0xFF1F1B3A), width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M33.5 5.5h8a2.5 2.5 0 0 1 2.5 2.5v4a2.5 2.5 0 0 1 -2.5 2.5h-8a2.5 2.5 0 0 1 -2.5 -2.5v-4a2.5 2.5 0 0 1 2.5 -2.5z", fill = Color(0xFFFFFFFF), stroke = Color(0xFF1F1B3A), width = 2.2f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                shape("M33.500 9h8M33.500 11.500h5", stroke = Color(0xFF2B6EF2), width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M15 27L33 27", stroke = Color(0xFF1F1B3A), width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M15 23h0a2 2 0 0 1 2 2v4a2 2 0 0 1 -2 2h0a2 2 0 0 1 -2 -2v-4a2 2 0 0 1 2 -2z", fill = Color(0xFFFF9A4A), stroke = Color(0xFF1F1B3A), width = 2f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
            }
            }.build()
    }

    val WaterRower: ImageVector by lazy {
        ImageVector.Builder("WaterRower", 48.dp, 48.dp, 48f, 48f).apply {
            shape("M14 1h20a13 13 0 0 1 13 13v20a13 13 0 0 1 -13 13h-20a13 13 0 0 1 -13 -13v-20a13 13 0 0 1 13 -13z", fill = Color(0xFFE3F4EE))
            group(scaleX = 0.86f, scaleY = 0.86f, pivotX = 25.3f, pivotY = 23f, translationX = -1.3f, translationY = 1f) {
                shape("M5 37H35", stroke = Color(0xFFA8672A), width = 3.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M5 37H35", stroke = Color(0x001F1B3A), width = 1f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                shape("M7 37v3M33 37v3", stroke = Color(0xFFA8672A), width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M16.2 31.5h5.6a2.2 2.2 0 0 1 2.2 2.2v0.1a2.2 2.2 0 0 1 -2.2 2.2h-5.6a2.2 2.2 0 0 1 -2.2 -2.2v-0.1a2.2 2.2 0 0 1 2.2 -2.2z", fill = Color(0xFFE8B86A), stroke = Color(0xFF1F1B3A), width = 2.2f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                shape("M35.5 14h0a8.5 8.5 0 0 1 8.5 8.5v4a8.5 8.5 0 0 1 -8.5 8.5h0a8.5 8.5 0 0 1 -8.5 -8.5v-4a8.5 8.5 0 0 1 8.5 -8.5z", fill = Color(0xFFFFFFFF), stroke = Color(0xFF1F1B3A), width = 2.6f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                shape("M28.500 26Q32 23.500 35.500 26T42.500 26V30Q42.500 34 36 34T28.500 30z", fill = Color(0xFF4AA8F0))
                shape("M28.500 26Q32 23.500 35.500 26T42.500 26", stroke = Color(0xFF1F1B3A), width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M33.8 29a1.7 1.7 0 1 0 3.4 0a1.7 1.7 0 1 0 -3.4 0z", fill = Color(0xFFFFFFFF))
                shape("M15 27L28 27", stroke = Color(0xFF1F1B3A), width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M15 23h0a2 2 0 0 1 2 2v4a2 2 0 0 1 -2 2h0a2 2 0 0 1 -2 -2v-4a2 2 0 0 1 2 -2z", fill = Color(0xFFFF9A4A), stroke = Color(0xFF1F1B3A), width = 2f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
            }
            }.build()
    }

    val Rp3: ImageVector by lazy {
        ImageVector.Builder("Rp3", 48.dp, 48.dp, 48f, 48f).apply {
            shape("M14 1h20a13 13 0 0 1 13 13v20a13 13 0 0 1 -13 13h-20a13 13 0 0 1 -13 -13v-20a13 13 0 0 1 13 -13z", fill = Color(0xFFEFE8FB))
            group(scaleX = 0.9f, scaleY = 0.9f, pivotX = 23f, pivotY = 24f, translationX = 1f, translationY = 0f) {
                shape("M4 38H42", stroke = Color(0xFF1F1B3A), width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M6 38v3M40 38v3", stroke = Color(0xFF1F1B3A), width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M11.2 31.5h5.6a2.2 2.2 0 0 1 2.2 2.2v0.1a2.2 2.2 0 0 1 -2.2 2.2h-5.6a2.2 2.2 0 0 1 -2.2 -2.2v-0.1a2.2 2.2 0 0 1 2.2 -2.2z", fill = Color(0xFFFFC84A), stroke = Color(0xFF1F1B3A), width = 2.2f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                shape("M27.2 34.5h10.6a2.2 2.2 0 0 1 2.2 2.2v0.1a2.2 2.2 0 0 1 -2.2 2.2h-10.6a2.2 2.2 0 0 1 -2.2 -2.2v-0.1a2.2 2.2 0 0 1 2.2 -2.2z", fill = Color(0xFF1F1B3A))
                shape("M23.5 26.5a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", fill = Color(0xFFB99AF0), stroke = Color(0xFF1F1B3A), width = 2.6f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                shape("M32.500 18.500V34.500M24.500 26.500H40.500M26.800 20.800L38.200 32.200M38.200 20.800L26.800 32.200", stroke = Color(0xFF1F1B3A), width = 1.3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M29.5 26.5a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z", fill = Color(0xFFFF9A4A), stroke = Color(0xFF1F1B3A), width = 2f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                shape("M13 22.500h7M15 26.500h5M13 30.500h7", stroke = Color(0x8C1F1B3A), width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M12 24L24.500 26.500", stroke = Color(0xFF1F1B3A), width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M8.5 21h0a2 2 0 0 1 2 2v4a2 2 0 0 1 -2 2h0a2 2 0 0 1 -2 -2v-4a2 2 0 0 1 2 -2z", fill = Color(0xFFFF9A4A), stroke = Color(0xFF1F1B3A), width = 2f, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
            }
            }.build()
    }

    val Strap: ImageVector by lazy {
        ImageVector.Builder("Strap", 48.dp, 48.dp, 48f, 48f).apply {
            shape("M14 1h20a13 13 0 0 1 13 13v20a13 13 0 0 1 -13 13h-20a13 13 0 0 1 -13 -13v-20a13 13 0 0 1 13 -13z", fill = Color(0xFFFFE6E3))
            group(scaleX = 0.86f, scaleY = 0.86f, pivotX = 24f, pivotY = 24f, translationX = 0f, translationY = 0f) {
                shape("M3 30Q24 36 45 30", stroke = Color(0xFF1F1B3A), width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M3 30Q24 36 45 30", stroke = Color(0xFF8FCBFF), width = 3.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M24 33C13 26 11 19 11 16.500a6.500 6.500 0 0 1 13-1.500a6.500 6.500 0 0 1 13 1.500c0 2.500-2 9.500-13 16.500z", fill = Color(0xFFFF7A7A), stroke = Color(0xFF1F1B3A), width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                shape("M14 22h6l2-4 3 8 2-4h7", stroke = Color(0xFFFFFFFF), width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            }
            }.build()
    }
}
