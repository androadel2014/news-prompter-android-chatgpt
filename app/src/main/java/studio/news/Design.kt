package studio.news

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

val Ink = Color(0xFF0F1517)
val Panel = Color(0xFF1C2629)
val Gold = Color(0xFFEBC681)
val Mist = Color(0xFFA9BAB9)
val Paper = Color(0xFFF4F2E9)
val Signal = Color(0xFFAD3F3F)

@Composable
fun NewsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme =
            darkColorScheme(
                primary = Gold,
                onPrimary = Ink,
                surface = Ink,
                onSurface = Paper,
                background = Ink,
                onBackground = Paper,
                secondary = Mist,
                surfaceVariant = Panel,
            ),
        content = content,
    )
}

class DeskSettings(private val p: SharedPreferences) {
    var speed by mutableIntStateOf(p.getInt("speed", 38))
        private set

    var font by mutableIntStateOf(p.getInt("font", 44))
        private set

    var mirror by mutableStateOf(p.getBoolean("mirror", false))
        private set

    var above by mutableStateOf(p.getBoolean("above", true))
        private set

    var awake by mutableStateOf(p.getBoolean("awake", false))
        private set

    var camera by mutableStateOf(p.getBoolean("camera", true))
        private set

    var front by mutableStateOf(p.getBoolean("front", true))
        private set

    fun speed(value: Int) {
        speed = value.coerceIn(5, 220)
        p.edit().putInt("speed", speed).apply()
    }

    fun font(value: Int) {
        font = value.coerceIn(26, 80)
        p.edit().putInt("font", font).apply()
    }

    fun mirror() {
        mirror = !mirror
        p.edit().putBoolean("mirror", mirror).apply()
    }

    fun layout() {
        above = !above
        p.edit().putBoolean("above", above).apply()
    }

    fun awake() {
        awake = !awake
        p.edit().putBoolean("awake", awake).apply()
    }

    fun camera(value: Boolean) {
        camera = value
        p.edit().putBoolean("camera", value).apply()
    }

    fun lens() {
        front = !front
        p.edit().putBoolean("front", front).apply()
    }
}

@Composable
fun Kicker(s: String) {
    Text(
        s.uppercase(),
        color = Gold,
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        letterSpacing = 1.5.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
fun Heading(s: String) {
    Text(
        s,
        color = Paper,
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 36.sp,
    )
}

@Composable
fun Detail(s: String) {
    Text(s, color = Mist, fontSize = 15.sp, lineHeight = 22.sp)
}

@Composable
fun Action(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Primary(
    label: String,
    modifier: Modifier = Modifier,
    color: Color = Gold,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 50.dp),
        shape = RoundedCornerShape(13.dp),
        colors =
            ButtonDefaults.buttonColors(
                containerColor = color,
                contentColor = if (color == Gold) Ink else Color.White,
            ),
    ) {
        Text(label, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun CardBlock(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun Toggle(label: String, checked: Boolean, enabled: Boolean = true, click: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(enabled = enabled, onClick = click),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, Modifier.weight(1f), color = Paper)
        Switch(checked = checked, onCheckedChange = { click() }, enabled = enabled)
    }
}

fun clock(ms: Long): String =
    java.lang.String.format(java.util.Locale.US, "%02d:%02d", ms / 60000, (ms / 1000) % 60)
