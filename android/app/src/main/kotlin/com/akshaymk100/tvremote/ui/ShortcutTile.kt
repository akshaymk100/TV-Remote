package com.akshaymk100.tvremote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akshaymk100.tvremote.model.AppShortcut

@Composable
fun ShortcutTile(shortcut: AppShortcut, size: Dp, onClick: () -> Unit) {
    val density = LocalDensity.current.density
    Column(
        Modifier
            .width(size + 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(size).clip(RoundedCornerShape(16.dp)).clearAndSetSemantics {}) {
            // The artwork is laid out for 80 dp and scales with the tile, not with the text size.
            CompositionLocalProvider(LocalDensity provides Density(density * (size / 80.dp), fontScale = 1f)) {
                Artwork(shortcut)
            }
        }
        Text(
            shortcut.name,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val dark = SolidColor(Color(0xFF141414))

@Composable
private fun Artwork(shortcut: AppShortcut) {
    val target = shortcut.target
    when {
        "netflix" in target -> Tile(dark) { Letters("N", 56.sp, FontWeight.Black, Color(0xFFE60A14)) }
        "youtube" in target -> Tile(dark) {
            Box(Modifier.size(54.dp, 38.dp).background(Color.Red, RoundedCornerShape(10.dp)), Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, Modifier.size(30.dp), Color.White)
            }
        }
        "amazonvideo" in target || "primevideo" in target -> Tile(SolidColor(Color(0xFF0A78FF))) {
            Letters("prime\nvideo", 20.sp, FontWeight.Bold, Color.White)
        }
        "hotstar" in target -> Tile(
            Brush.linearGradient(listOf(Color(0xFF32ADE6), Color(0xFF007AFF), Color(0xFFAF52DE), Color(0xFFFF2D55))),
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, Modifier.size(44.dp), Color.White)
        }
        else -> Tile(SolidColor(Theme.button)) {
            Letters(shortcut.name.take(1).uppercase(), 38.sp, FontWeight.SemiBold, Theme.icon)
        }
    }
}

@Composable
private fun Tile(background: Brush, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(background), Alignment.Center) { content() }
}

@Composable
private fun Letters(text: String, size: TextUnit, weight: FontWeight, color: Color) {
    Text(text, color = color, fontSize = size, lineHeight = size, fontWeight = weight, textAlign = TextAlign.Center)
}
