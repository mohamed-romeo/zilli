package app.zilli.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import app.zilli.R

val Navy = Color(0xFF1F2A4E)
val DarkRed = Color(0xFF8B1A1A)
val Red = DarkRed
val Cream = Color(0xFFF4EFE8)
val CardBorder = Color(0xFFE0D8CC)
val Muted = Color(0xFF5E6275)
val Ok = Color(0xFF217A3E)
val TileBrown = Color(0xFF6E4C30)
val TileBlue = Color(0xFF2A5A8A)
val TileAmber = Color(0xFF9A5B00)
val WarnBg = Color(0xFFFFF4DB)
val WarnBorder = Color(0xFFEBD58A)
val WarnText = Color(0xFF5C4500)
val Ink = Color(0xFF1B1B1B)
val Hairline = Color(0xFFE6DFD4)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun cairo(w: Int) = Font(R.font.cairo, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val CairoFamily = FontFamily(cairo(400), cairo(600), cairo(700), cairo(800))

@Composable
fun ZilliTheme(dark: Boolean, content: @Composable () -> Unit) {
    val scheme = if (dark) darkColorScheme(primary = Color(0xFF9DB7F0), onPrimary = Color.Black, background = Color(0xFF14110F),
        surface = Color(0xFF211C19), onSurface = Color.White, onBackground = Color.White, secondary = Color(0xFFFF8A80), error = Color(0xFFFF8A80))
    else lightColorScheme(primary = Navy, onPrimary = Color.White, background = Cream, surface = Color.White,
        onSurface = Ink, onBackground = Ink, secondary = DarkRed, error = DarkRed)
    val base = Typography()
    val typo = Typography(
        displayLarge = base.displayLarge.copy(fontFamily = CairoFamily), headlineMedium = base.headlineMedium.copy(fontFamily = CairoFamily),
        titleLarge = base.titleLarge.copy(fontFamily = CairoFamily), titleMedium = base.titleMedium.copy(fontFamily = CairoFamily),
        bodyLarge = base.bodyLarge.copy(fontFamily = CairoFamily), bodyMedium = base.bodyMedium.copy(fontFamily = CairoFamily),
        bodySmall = base.bodySmall.copy(fontFamily = CairoFamily), labelLarge = base.labelLarge.copy(fontFamily = CairoFamily),
        labelMedium = base.labelMedium.copy(fontFamily = CairoFamily), labelSmall = base.labelSmall.copy(fontFamily = CairoFamily)
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = scheme, typography = typo) {
            ProvideTextStyle(TextStyle(fontFamily = CairoFamily), content)
        }
    }
}
