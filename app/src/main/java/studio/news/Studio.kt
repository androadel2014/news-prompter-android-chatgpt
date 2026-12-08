package studio.news

import android.Manifest
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Studio(host: StudioActivity) {
    val app = host.studio
    val config = remember { DeskSettings(app.prefs) }
    val rig = host.rig
    val revision by app.store.revision.collectAsState()
    val stories = remember(revision) { app.store.stories() }
    var selected by rememberSaveable {
        mutableStateOf(app.prefs.getString("selected", "").orEmpty())
    }
    var assignment by rememberSaveable {
        mutableStateOf(app.prefs.getBoolean("selectedAssignment", false))
    }
    val story = remember(selected, assignment, revision) { app.store.get(selected, assignment) }
    var page by rememberSaveable { mutableStateOf("") }
    var intro by rememberSaveable {
        mutableIntStateOf(if (app.prefs.getBoolean("intro", false)) 0 else 1)
    }
    var playing by remember { mutableStateOf(false) }
    var full by rememberSaveable { mutableStateOf(false) }
    var controls by rememberSaveable { mutableStateOf(true) }
    var picker by remember { mutableStateOf(false) }
    var pendingStart by remember { mutableStateOf(false) }
    val scroll = key(selected, assignment) { rememberLazyListState() }
    val scope = rememberCoroutineScope()
    val paras =
        remember(story?.body) {
            story?.body.orEmpty().lines().map(String::trim).filter(String::isNotEmpty)
        }
    fun select(id: String, isAssignment: Boolean) {
        selected = id
        assignment = isAssignment
        playing = false
        page = ""
        picker = false
        app.prefs
            .edit()
            .putString("selected", id)
            .putBoolean("selectedAssignment", isAssignment)
            .apply()
    }
    LaunchedEffect(host.pushId, rig.active) {
        host.pushId
            ?.takeIf { !rig.active }
            ?.let {
                select(it, true)
                host.pushId = null
                controls = true
            }
    }
    val density = LocalDensity.current.density
    LaunchedEffect(playing, scroll, config.speed, page) {
        if (!playing || (page.isNotEmpty() && page != "Controls")) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (playing) {
            val now = withFrameNanos { it }
            val delta = ((now - last) / 1e9).coerceIn(0.0, 0.1)
            last = now
            if (!scroll.isScrollInProgress)
                scroll.scrollBy((config.speed * density * delta).toFloat())
            if (!scroll.canScrollForward) playing = false
        }
    }
    val awake = playing || rig.active || config.awake
    DisposableEffect(awake) {
        if (awake) host.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { host.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    DisposableEffect(full) {
        val sys = WindowCompat.getInsetsController(host.window, host.window.decorView)
        sys.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (full) sys.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { sys.show(WindowInsetsCompat.Type.systemBars()) }
    }
    BackHandler(enabled = full || !controls || rig.active) {
        if (page.isNotEmpty()) page = ""
        else if (rig.active) host.tell("Use STOP VIDEO RECORDING to finish this take.")
        else {
            full = false
            controls = true
        }
    }
    val camPermission = remember(host.permissionEpoch) { host.granted(Manifest.permission.CAMERA) }
    LaunchedEffect(pendingStart, rig.ready, rig.status) {
        if (pendingStart && rig.ready) {
            pendingStart = false
            rig.start(story)
        } else if (pendingStart && rig.status.startsWith("Camera unavailable")) {
            pendingStart = false
            host.tell(rig.status)
        }
    }
    if (intro != 0) {
        Intro(
            host,
            intro,
            { intro = 2 },
            {
                intro = 0
                app.prefs.edit().putBoolean("intro", true).apply()
            },
        )
        return
    }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .background(Color.Black)
            .then(if (full) Modifier else Modifier.safeDrawingPadding())
    ) {
        val guide = maxHeight * .38f
        val header = if (full) 0.dp else 54.dp
        val cameraHeight =
            (maxHeight * .28f).coerceAtMost((guide - header - 6.dp).coerceAtLeast(1.dp))
        val dock = if (controls || rig.active) 112.dp else 54.dp
        val cam = config.camera && camPermission
        val top = header + if (cam && config.above) cameraHeight else 0.dp
        val bottom = dock + if (cam && !config.above) cameraHeight else 0.dp
        val guideInReader = (guide - top).coerceAtLeast(0.dp)
        val scopeHeight = (maxHeight - top - bottom).coerceAtLeast(1.dp)
        Box(Modifier.fillMaxSize().padding(top = top, bottom = bottom)) {
            if (paras.isEmpty())
                Column(
                    Modifier.align(Alignment.Center).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Kicker(if (assignment && selected.isNotBlank()) "Assignment" else "Script desk")
                    Detail(
                        if (assignment && selected.isNotBlank())
                            "Waiting for this script from Drive. Connect and sync your inbox."
                        else
                            "Choose a script or create one to start prompting. You can also film without a script."
                    )
                    Action(
                        if (assignment && selected.isNotBlank()) "Open inbox"
                        else "Open script library"
                    ) {
                        page = if (assignment && selected.isNotBlank()) "Assignments" else "Scripts"
                    }
                }
            else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = scroll,
                    contentPadding =
                        PaddingValues(
                            top = guideInReader,
                            bottom = (scopeHeight - guideInReader).coerceAtLeast(0.dp),
                        ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(paras.size) { i ->
                        val rtl =
                            remember(paras[i]) {
                                java.text
                                    .Bidi(paras[i], java.text.Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
                                    .baseIsLeftToRight()
                                    .not()
                            }
                        Text(
                            paras[i],
                            modifier =
                                Modifier.fillMaxWidth()
                                    .clickable { scope.launch { scroll.scrollToItem(i) } }
                                    .padding(horizontal = 20.dp)
                                    .graphicsLayer { scaleX = if (config.mirror) -1f else 1f },
                            color = Color.White,
                            fontSize = config.font.sp,
                            lineHeight = (config.font * 1.28f).sp,
                            textAlign = if (rtl) TextAlign.Right else TextAlign.Left,
                            style =
                                LocalTextStyle.current.copy(
                                    textDirection =
                                        if (rtl) TextDirection.Rtl else TextDirection.Ltr
                                ),
                        )
                    }
                }
                HorizontalDivider(
                    Modifier.offset(y = guideInReader),
                    color = Gold.copy(alpha = .7f),
                    thickness = 1.dp,
                )
            }
        }
        if (cam) {
            Box(
                Modifier.align(if (config.above) Alignment.TopCenter else Alignment.BottomCenter)
                    .then(
                        if (config.above) Modifier.padding(top = header)
                        else Modifier.padding(bottom = dock)
                    )
                    .fillMaxWidth()
                    .height(cameraHeight)
                    .background(Ink),
                contentAlignment = Alignment.Center,
            ) {
                val view = remember {
                    PreviewView(host).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                }
                AndroidView(
                    factory = { view },
                    modifier = Modifier.fillMaxHeight().aspectRatio(9f / 16f),
                )
                DisposableEffect(view, config.front) {
                    rig.bind(view, config.front)
                    onDispose { rig.release() }
                }
                Text(
                    if (config.front) "SELFIE" else "REAR",
                    Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
                    fontSize = 10.sp,
                    color = Mist,
                    letterSpacing = 1.sp,
                )
                Column(
                    Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    Kicker(config.speed.toString())
                    Text("Speed", fontSize = 12.sp, color = Mist)
                }
                if (!rig.ready)
                    Text(
                        rig.status,
                        Modifier.align(Alignment.BottomCenter).background(Ink.copy(alpha = .85f)),
                        fontSize = 12.sp,
                        color = Paper,
                    )
            }
        }
        if (!full)
            Row(
                Modifier.fillMaxWidth().height(header).background(Ink).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    TextButton(onClick = { picker = true }, enabled = !rig.active) {
                        Text(
                            story?.title ?: "Choose a script ▾",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    DropdownMenu(
                        expanded = picker,
                        onDismissRequest = { picker = false },
                        modifier = Modifier.widthIn(max = 330.dp).heightIn(max = 460.dp),
                    ) {
                        for (group in listOf(false, true)) {
                            Text(
                                if (group) "Assignments" else "Scripts",
                                Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                color = Gold,
                                fontWeight = FontWeight.Bold,
                            )
                            val items = stories.filter { it.assignment == group }
                            if (items.isEmpty())
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (group) "No assignments yet" else "No saved scripts"
                                        )
                                    },
                                    onClick = {},
                                    enabled = false,
                                )
                            items.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text(s.title, maxLines = 2) },
                                    onClick = { select(s.id, s.assignment) },
                                )
                            }
                        }
                    }
                }
                Action("Studio", enabled = !rig.active) { page = "Studio" }
            }
        Column(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Ink)
                .padding(horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (controls)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { playing = !playing }, enabled = paras.isNotEmpty()) {
                        Text(if (playing) "Pause" else "Play")
                    }
                    TextButton(onClick = { page = "Controls" }) { Text("Controls") }
                    TextButton(onClick = { controls = false }) { Text("Hide bar") }
                    if (rig.active)
                        Text(
                            "● REC " + clock(rig.elapsed),
                            color = Color(0xFFFF9C94),
                            fontWeight = FontWeight.Bold,
                        )
                }
            if (controls || rig.active)
                Primary(
                    if (rig.active) "STOP VIDEO RECORDING"
                    else if (!config.camera) "Turn camera ON — film video"
                    else "START VIDEO RECORDING",
                    Modifier.fillMaxWidth(),
                    if (rig.active) Signal else Gold,
                ) {
                    when {
                        rig.active -> rig.stop()
                        !config.camera -> host.cameraAccess { config.camera(true) }
                        else ->
                            host.cameraAccess {
                                if (rig.ready) rig.start(story)
                                else if (cam && rig.status.startsWith("Camera unavailable"))
                                    host.tell(rig.status)
                                else pendingStart = true
                            }
                    }
                }
            if (!controls)
                TextButton(onClick = { controls = true }) {
                    Text(
                        if (rig.active) "● REC " + clock(rig.elapsed) + "   ·   Show controls"
                        else "Show controls"
                    )
                }
            Spacer(Modifier.height(5.dp))
        }
    }
    if (page.isNotEmpty()) {
        ModalBottomSheet(
            onDismissRequest = { page = "" },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Ink,
        ) {
            key(page) {
                when (page) {
                    "Controls" ->
                        Controls(
                            config,
                            rig.active,
                            full,
                            {
                                full = !full
                                page = ""
                            },
                            {
                                val current =
                                    scroll.layoutInfo.visibleItemsInfo
                                        .lastOrNull { it.offset <= 0 }
                                        ?.index ?: scroll.firstVisibleItemIndex
                                val index =
                                    when (it) {
                                        "Next" -> current + 1
                                        "Previous" -> current - 1
                                        else -> 0
                                    }
                                if (paras.isNotEmpty())
                                    scope.launch {
                                        scroll.scrollToItem(index.coerceIn(paras.indices))
                                    }
                                page = ""
                            },
                            { page = "" },
                        )
                    else ->
                        DeskPages(
                            host,
                            page,
                            stories,
                            revision,
                            { page = it },
                            { s -> select(s.id, s.assignment) },
                        )
                }
            }
        }
    }
}
