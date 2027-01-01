package app.zilli.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** White card with a warm border, matching the approved Zilli style. */
@Composable
fun ZCard(modifier: Modifier = Modifier, redEdge: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(modifier.fillMaxWidth()) {
        if (redEdge) Box(Modifier.matchParentSize().padding(start = 6.dp).clip(shape).background(DarkRed))
        Column(Modifier.fillMaxWidth().padding(end = if (redEdge) 6.dp else 0.dp).clip(shape)
            .background(MaterialTheme.colorScheme.surface).border(1.dp, CardBorder, shape).padding(16.dp), content = content)
    }
}

/** Compact screen header: name, one-line subtitle, badge, hairline rule under it. */
@Composable
fun BrandHeader(title: String, sub: String, badge: String? = null, onBack: (() -> Unit)? = null, compact: Boolean = false) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = if (compact) 5.dp else 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = if (compact) 20.sp else 24.sp, fontWeight = FontWeight.ExtraBold, color = Navy, maxLines = 1)
                Text(sub, fontSize = if (compact) 10.5.sp else 12.sp, color = Muted, maxLines = 1)
            }
            if (badge != null) Box(Modifier.clip(RoundedCornerShape(50)).background(Navy).padding(horizontal = if (compact) 9.dp else 11.dp, vertical = 4.dp)) {
                Text(badge, color = Color.White, fontSize = if (compact) 10.sp else 11.sp, fontWeight = FontWeight.Bold)
            }
            if (onBack != null) TextButton(onClick = onBack) { Text("رجوع ›", fontSize = 14.sp, color = Navy) }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
        Spacer(Modifier.height(if (compact) 7.dp else 10.dp))
    }
}

/** Navy section bar with a dark-red edge. */
@Composable
fun SectionBar(text: String) {
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().padding(start = 6.dp).clip(shape).background(DarkRed))
        Box(Modifier.fillMaxWidth().padding(end = 6.dp).clip(shape).background(Navy).padding(horizontal = 18.dp, vertical = 12.dp)) {
            Text(text, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, color: Color = DarkRed, outline: Boolean = false, onClick: () -> Unit) {
    if (outline) OutlinedButton(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp),
        border = BorderStroke(2.dp, Navy), colors = ButtonDefaults.outlinedButtonColors(contentColor = Navy)) {
        Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    } else Button(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) {
        Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

@Composable
fun Screen(title: String, onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBar(title, onBack = onBack)
        Column(Modifier.weight(1f).navigationBarsPadding().padding(14.dp), content = content)
    }
}

@Composable
fun Note(text: String, warn: Boolean = false) {
    val shape = RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(if (warn) WarnBg else Color(0xFFEFF2FA))
        .border(1.dp, if (warn) WarnBorder else CardBorder, shape).padding(horizontal = 11.dp, vertical = 9.dp)) {
        Box(Modifier.size(18.dp).clip(RoundedCornerShape(50)).background(if (warn) TileAmber else Navy), Alignment.Center) {
            Text("!", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 12.sp, lineHeight = 17.sp, color = if (warn) WarnText else Ink, modifier = Modifier.weight(1f))
    }
}

/** Navy top bar with the dark-red rule under it, matching the web shell. */
@Composable
fun TopBar(title: String, sub: String? = null, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().background(Navy).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                    Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    if (sub != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(sub, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, modifier = Modifier.padding(bottom = 3.dp))
                    }
                }
                actions()
                if (onBack != null) IconBtn("رجوع", onBack)
            }
        }
        Box(Modifier.fillMaxWidth().height(4.dp).background(DarkRed))
    }
}

/** Small translucent button used inside [TopBar]. */
@Composable
fun IconBtn(text: String, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.16f))
        .clickable { onClick() }.padding(horizontal = 12.dp, vertical = 8.dp), Alignment.Center) {
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** Big identity card at the top of the home screen. */
@Composable
fun HeroCard(name: String, tag: String, badge: String? = null) {
    val shape = RoundedCornerShape(22.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface).border(1.dp, CardBorder, shape).padding(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (badge != null) Box(Modifier.clip(RoundedCornerShape(50)).background(Navy).padding(horizontal = 14.dp, vertical = 5.dp)) {
                Text(badge, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Text(name, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
            Text(tag, fontSize = 15.sp, color = Muted)
        }
    }
}
