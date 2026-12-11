package com.veilleparc.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Same calm palette as the desktop console.
object Palette {
    val background = Color(0xFFF5F7F5)
    val surface = Color.White
    val surfaceMuted = Color(0xFFF8FAF8)
    val border = Color(0xFFE3E8E4)
    val text = Color(0xFF1C2620)
    val textSoft = Color(0xFF4A5A50)
    val muted = Color(0xFF7D8B82)
    val accent = Color(0xFF2E8B57)
    val accentStrong = Color(0xFF256F46)
    val accentSoft = Color(0xFFE9F4ED)
    val danger = Color(0xFFB5533F)
    val dangerSoft = Color(0xFFFBEFEB)
    val warn = Color(0xFF9A6B1C)
    val warnSoft = Color(0xFFFBF5E8)
    val cpu = Color(0xFF4F8FB8)
    val ram = Color(0xFF8D82C9)
    val disk = Color(0xFFD3A04A)
    val track = Color(0xFFEDF1EE)
    val phoneTag = Color(0xFFEEF1F8)
    val phoneTagText = Color(0xFF4F5F8A)
}

@Composable
fun VeilleParcTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Palette.accent,
            onPrimary = Color.White,
            primaryContainer = Palette.accentSoft,
            onPrimaryContainer = Palette.accentStrong,
            secondaryContainer = Palette.accentSoft,
            onSecondaryContainer = Palette.accentStrong,
            background = Palette.background,
            onBackground = Palette.text,
            surface = Palette.surface,
            onSurface = Palette.text,
            surfaceVariant = Palette.surfaceMuted,
            onSurfaceVariant = Palette.textSoft,
            surfaceContainer = Palette.surface,
            outline = Palette.border,
            outlineVariant = Palette.border,
            error = Palette.danger,
        ),
        content = content,
    )
}

/** White card with a thin border, the basic block of every screen. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = Palette.surface,
        border = BorderStroke(1.dp, Palette.border),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Palette.text)
}

@Composable
fun SmallLabel(text: String, color: Color = Palette.muted) {
    Text(text.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, color = color)
}

@Composable
fun Pill(text: String, background: Color, color: Color, dot: Boolean = false) {
    Row(
        Modifier.clip(RoundedCornerShape(20.dp)).background(background).padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (dot) Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

/** Label, big value and a thin bar, as on the console's device cards. */
@Composable
fun MetricBar(label: String, value: String, fraction: Float?, color: Color, modifier: Modifier = Modifier, note: String? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SmallLabel(label)
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (fraction == null) Palette.muted else Palette.text)
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)).background(Palette.track)) {
            if (fraction != null) Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.85f)))
        }
        if (note != null) Text(note, fontSize = 11.sp, color = Palette.accent)
    }
}

/** Green or red result box with an optional hint, like the console's test results. */
@Composable
fun ResultBox(ok: Boolean, title: String, message: String? = null, hint: String? = null) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = if (ok) Palette.accentSoft else Palette.dangerSoft,
        border = BorderStroke(1.dp, if (ok) Color(0xFFCFE6D7) else Color(0xFFECD0C8)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = if (ok) Palette.accentStrong else Palette.danger)
            if (message != null) Text(message, fontSize = 13.sp, color = if (ok) Palette.accentStrong else Palette.danger)
            if (hint != null) Text(hint, fontSize = 13.sp, color = Palette.textSoft)
        }
    }
}

@Composable
fun VSpace(height: Int) = Spacer(Modifier.height(height.dp))
