package eu.pulseengine.lichtbild.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Washi paper and sumi ink, as on the web pages, for phones without
// dynamic colour.
private val Light = lightColorScheme(
    primary = Color(0xFF9C3D2B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD3),
    onPrimaryContainer = Color(0xFF3E0500),
    secondary = Color(0xFF5E5A52),
    background = Color(0xFFF7F3EC),
    onBackground = Color(0xFF1F1C18),
    surface = Color(0xFFF7F3EC),
    onSurface = Color(0xFF1F1C18),
    surfaceContainer = Color(0xFFEFE9DF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFFB4A5),
    onPrimary = Color(0xFF5F1508),
    primaryContainer = Color(0xFF7E2A1A),
    onPrimaryContainer = Color(0xFFFFDAD3),
    secondary = Color(0xFFCAC4B9),
    background = Color(0xFF161412),
    onBackground = Color(0xFFEAE1D8),
    surface = Color(0xFF161412),
    onSurface = Color(0xFFEAE1D8),
    surfaceContainer = Color(0xFF221F1C),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LichtbildTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
