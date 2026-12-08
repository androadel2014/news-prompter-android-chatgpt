package studio.news

import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import kotlin.math.roundToInt

@Composable
private fun DeskColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

@Composable
fun Intro(host: StudioActivity, step: Int, next: () -> Unit, finish: () -> Unit) {
    Column(
        Modifier.fillMaxSize()
            .background(Ink)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Kicker("News Prompter ChatGPT   /   0$step")
        HorizontalDivider(color = Gold)
        Heading(if (step == 1) "Your mobile newsroom" else "Set up your studio")
        if (step == 1) {
            Detail("Read your script beside the selfie camera and record the story in one take.")
            CardBlock {
                Kicker("Assignment desk")
                Text(
                    "Receive a headline. Open the script. Start filming.",
                    color = Paper,
                    fontSize = 23.sp,
                    lineHeight = 29.sp,
                )
                Detail(
                    "Connect your Google Drive to receive assignments and return finished videos to your assistant."
                )
            }
            if (host.account.isNotEmpty()) Detail("Connected as " + host.account)
            Action("Sign in with Google", Modifier.fillMaxWidth()) { host.connect() }
            Primary(
                if (host.account.isEmpty()) "Continue offline" else "Continue",
                Modifier.fillMaxWidth(),
                onClick = next,
            )
        } else {
            CardBlock {
                Kicker("Camera and microphone")
                Detail(
                    "Allow both so your video includes your voice. Filming starts when you press the recording button."
                )
                Action("Grant camera and microphone") { host.cameraAccess() }
            }
            CardBlock {
                Kicker("Breaking stories")
                Detail(
                    "Allow notifications so your assistant can alert you when a script is ready to film."
                )
                Action("Allow assignment alerts") { host.alerts() }
            }
            Primary("Open filming studio", Modifier.fillMaxWidth(), onClick = finish)
        }
    }
}

@Composable
private fun Adjust(label: String, n: Int, range: IntRange, set: (Int) -> Unit) {
    CardBlock {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = Paper)
            Kicker(n.toString())
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Action("−", Modifier.width(54.dp), n > range.first) { set(n - 1) }
            Slider(
                value = n.toFloat(),
                onValueChange = { set(it.roundToInt()) },
                modifier = Modifier.weight(1f),
                valueRange = range.first.toFloat()..range.last.toFloat(),
            )
            Action("+", Modifier.width(54.dp), n < range.last) { set(n + 1) }
        }
    }
}

@Composable
fun Controls(
    cfg: DeskSettings,
    recording: Boolean,
    full: Boolean,
    toggleFull: () -> Unit,
    jump: (String) -> Unit,
    close: () -> Unit,
) {
    DeskColumn {
        Heading("Prompt controls")
        Adjust("Scroll speed", cfg.speed, 5..220, cfg::speed)
        Adjust("Font size", cfg.font, 26..80, cfg::font)
        CardBlock {
            Kicker("Paragraph navigation")
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Action("Previous", Modifier.weight(1f)) { jump("Previous") }
                Action("Next", Modifier.weight(1f)) { jump("Next") }
                Action("Restart", Modifier.weight(1f)) { jump("Restart") }
            }
        }
        CardBlock {
            Toggle("Mirror text", cfg.mirror, click = cfg::mirror)
            Toggle("Keep screen awake", cfg.awake, click = cfg::awake)
            Detail("The screen stays awake automatically while playing or recording.")
            Action(if (full) "Exit fullscreen" else "Enter fullscreen", onClick = toggleFull)
        }
        CardBlock {
            Toggle("Camera on", cfg.camera, !recording) { cfg.camera(!cfg.camera) }
            Action(
                "Camera: " + if (cfg.above) "Above script" else "Below script",
                enabled = !recording,
                onClick = cfg::layout,
            )
            Action(
                if (cfg.front) "Switch to back camera" else "Switch to selfie camera",
                enabled = !recording,
                onClick = cfg::lens,
            )
        }
        Primary("Back to prompter", Modifier.fillMaxWidth(), onClick = close)
    }
}

@Composable
fun DeskPages(
    host: StudioActivity,
    page: String,
    stories: List<Story>,
    revision: Long,
    go: (String) -> Unit,
    open: (Story) -> Unit,
) {
    val db = host.studio.store
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<Story?>(null) }
    if (editing != null) {
        val prior = remember(editing) { db.get(editing!!, false) }
        var title by rememberSaveable { mutableStateOf(prior?.title.orEmpty()) }
        var body by rememberSaveable { mutableStateOf(prior?.body.orEmpty()) }
        DeskColumn {
            Heading(if (prior == null) "New script" else "Edit script")
            OutlinedTextField(
                title,
                { title = it },
                label = { Text("Script title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                body,
                { body = it },
                label = { Text("Script text") },
                minLines = 6,
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                modifier = Modifier.fillMaxWidth(),
            )
            Detail("Start a new line for each paragraph. Arabic and English are supported.")
            Button(
                enabled = title.isNotBlank() && body.isNotBlank(),
                onClick = {
                    db.save(
                        Story(
                            prior?.id ?: UUID.randomUUID().toString(),
                            title.trim(),
                            body,
                            System.currentTimeMillis(),
                            false,
                        )
                    )
                    editing = null
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            ) {
                Text("Save script")
            }
            Action("Cancel edit") { editing = null }
        }
        return
    }
    DeskColumn {
        Kicker("News Prompter ChatGPT")
        Heading(page)
        when (page) {
            "Studio" -> {
                listOf(
                        "Scripts" to "Write and edit your local script library.",
                        "Assignments" to "Open a story from your assistant.",
                        "My recordings" to "Play your takes and check their upload status.",
                        "Drive settings" to
                            (host.account.ifEmpty {
                                "Connect your account and manage assignment alerts."
                            }),
                    )
                    .forEach { (name, desc) ->
                        Row(
                            Modifier.fillMaxWidth()
                                .background(Panel, RoundedCornerShape(16.dp))
                                .clickable { go(name) }
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    name,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Paper,
                                )
                                Detail(desc)
                            }
                            Text("›", color = Gold, fontSize = 24.sp)
                        }
                    }
            }
            "Scripts",
            "Assignments" -> {
                val inbox = page == "Assignments"
                if (inbox) {
                    Action(
                        if (host.account.isEmpty()) "Connect Google Drive" else "Sync assignments"
                    ) {
                        if (host.account.isEmpty()) host.connect()
                        else {
                            Jobs.sync(host)
                            host.tell("Inbox refresh queued")
                        }
                    }
                } else Primary("Create script") { editing = "" }
                val list = stories.filter { it.assignment == inbox }
                if (list.isEmpty())
                    CardBlock {
                        Detail(
                            if (inbox)
                                "No assignments yet — when your assistant sends you a story, it appears here."
                            else
                                "No scripts yet. Create a script to keep it on this device and read it while filming."
                        )
                    }
                list.forEach { s ->
                    CardBlock {
                        Kicker(
                            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                .format(Date(s.time))
                        )
                        Text(s.title, color = Paper, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        if (s.body.isEmpty()) Detail("Waiting for script from Drive")
                        Action("Open in prompter") { open(s) }
                        if (!inbox)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Action("Edit script") { editing = s.id }
                                Action("Delete") { remove = s }
                            }
                    }
                }
            }
            "My recordings" -> {
                if (host.account.isEmpty()) Action("Connect Drive for uploads") { host.connect() }
                val takes = remember(revision) { db.takes() }
                if (takes.isEmpty())
                    CardBlock {
                        Detail(
                            "No recordings yet. Start video recording in the prompter, then stop to save your first take here."
                        )
                    }
                takes.forEach { t ->
                    CardBlock {
                        val date =
                            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                .format(Date(t.time))
                        Kicker(date + "   /   " + clock(t.duration))
                        Text(t.title, color = Paper, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Detail(
                            when (t.state) {
                                "waiting" -> "Waiting to upload"
                                "uploading" -> "Uploading…"
                                "uploaded" -> "Uploaded"
                                "capturing" -> "Recording"
                                else -> "Interrupted recording"
                            }
                        )
                        if (t.state == "uploaded" && !t.renamed && t.story.isNotEmpty())
                            Detail("Video uploaded. Waiting to mark its assignment done.")
                        if (t.duration > 0)
                            Action("Play video") {
                                val uri =
                                    FileProvider.getUriForFile(
                                        host,
                                        host.packageName + ".takes",
                                        db.file(t.id),
                                    )
                                runCatching {
                                        host.startActivity(
                                            Intent(Intent.ACTION_VIEW)
                                                .setDataAndType(uri, "video/mp4")
                                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        )
                                    }
                                    .onFailure {
                                        host.tell("Install a video player to open this MP4.")
                                    }
                            }
                    }
                }
            }
            "Drive settings" -> {
                val prefs = host.studio.prefs
                var note by remember { mutableStateOf(prefs.getString("syncNote", "")) }
                DisposableEffect(prefs) {
                    val listener =
                        SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
                            if (k == "syncNote") note = prefs.getString(k, "")
                        }
                    prefs.registerOnSharedPreferenceChangeListener(listener)
                    onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
                }
                CardBlock {
                    Kicker("Google Drive")
                    Detail(
                        host.account.ifEmpty {
                            "Sign in to receive assignments and upload videos. Local prompting and filming work offline."
                        }
                    )
                    note?.takeIf { it.isNotEmpty() }?.let { Detail(it) }
                    Action(
                        if (host.account.isEmpty()) "Sign in with Google"
                        else "Reconnect Google account"
                    ) {
                        host.connect()
                    }
                    if (host.account.isNotEmpty())
                        Action("Sync now") {
                            Jobs.sync(host)
                            Jobs.token(host)
                            Jobs.restore(host)
                            host.tell("Sync queued")
                        }
                }
                CardBlock {
                    Kicker("Assignment alerts")
                    Detail(
                        "Allow notifications to receive a headline and jump directly to its script."
                    )
                    Action("Enable assignment alerts") { host.alerts() }
                }
            }
        }
        if (page != "Studio") Action("Back to studio") { go("Studio") }
        Action("Return to prompter") { go("") }
    }
    remove?.let { s ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Delete this script?") },
            text = { Text(s.title) },
            confirmButton = {
                TextButton(
                    onClick = {
                        db.deleteScript(s.id)
                        remove = null
                    }
                ) {
                    Text("Delete script")
                }
            },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Keep script") } },
        )
    }
}
