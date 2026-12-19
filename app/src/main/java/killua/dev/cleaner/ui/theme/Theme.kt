package killua.dev.cleaner.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.colorResource
import killua.dev.arsenal.material.colors.ArsenalTheme
import killua.dev.arsenal.material.colors.ArsenalThemeMode
import killua.dev.cleaner.R
import killua.dev.cleaner.data.settings.ThemeMode

@Composable
fun CleanerTheme(
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    content: @Composable () -> Unit,
) {
    ArsenalTheme(
        seed = colorResource(R.color.brand_seed),
        themeMode = when (themeMode) {
            ThemeMode.System -> ArsenalThemeMode.System
            ThemeMode.Light -> ArsenalThemeMode.Light
            ThemeMode.Dark -> ArsenalThemeMode.Dark
        },
        dynamicColor = dynamicColor,
        content = content,
    )
}
