package com.meloder.app.ui.theme

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode

/**
 * True when system animations are disabled (`Settings.Global.ANIMATOR_DURATION_SCALE == 0f`).
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * True when translucent chrome should collapse to a solid true-black surface.
 */
val LocalReducedTransparency = staticCompositionLocalOf { false }

private fun readAnimatorScaleIsZero(context: Context): Boolean = try {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
} catch (_: SecurityException) {
    false
}

@Composable
fun rememberReducedMotion(): Boolean {
    if (LocalInspectionMode.current) return false

    val context = LocalContext.current
    var reducedMotion by remember(context) {
        mutableStateOf(readAnimatorScaleIsZero(context))
    }

    DisposableEffect(context) {
        val resolver = context.contentResolver
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reducedMotion = readAnimatorScaleIsZero(context)
            }
        }
        resolver.registerContentObserver(uri, false, observer)
        onDispose {
            resolver.unregisterContentObserver(observer)
        }
    }

    return reducedMotion
}

/**
 * Dark-only Meloder theme. Dynamic wallpaper colors and light mode are intentionally omitted
 * to preserve the quiet, true-black monochrome palette.
 */
@Composable
fun MeloderTheme(
    reducedMotion: Boolean = rememberReducedMotion(),
    reducedTransparency: Boolean = reducedMotion,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalReducedMotion provides reducedMotion,
        LocalReducedTransparency provides reducedTransparency,
    ) {
        MaterialTheme(
            colorScheme = MeloderDarkColorScheme,
            typography = MeloderTypography,
            content = content,
        )
    }
}
