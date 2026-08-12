package ru.nc777.kartnitsa.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary=Color(0xFF5F4B8B), onPrimary=Color.White, primaryContainer=Color(0xFFE8DEFF),
    secondary=Color(0xFF006A61), tertiary=Color(0xFF8B4A5B), background=Color(0xFFFFF8FF),
    surface=Color(0xFFFFF8FF), surfaceVariant=Color(0xFFE7E0EB)
)
private val DarkColors = darkColorScheme(
    primary=Color(0xFFD0BCFF), onPrimary=Color(0xFF37275F), primaryContainer=Color(0xFF4E3A77),
    secondary=Color(0xFF52DBCA), tertiary=Color(0xFFFFB1C3), background=Color(0xFF141218),
    surface=Color(0xFF141218), surfaceVariant=Color(0xFF49454F)
)

@Composable fun KartnitsaTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (Build.VERSION.SDK_INT >= 31) {
        val context=LocalContext.current
        if(darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if(darkTheme) DarkColors else LightColors
    val view=LocalView.current
    if(!view.isInEditMode) {
        val window=(view.context as Activity).window
        window.statusBarColor=Color.Transparent.value.toInt()
        WindowCompat.getInsetsController(window,view).isAppearanceLightStatusBars=!darkTheme
    }
    MaterialTheme(colorScheme=colors, typography=Typography(), content=content)
}
