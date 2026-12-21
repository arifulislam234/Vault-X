@file:OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.dparadox.vaultx.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.navigation.NavController
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun ViewerBar(title: String, nav: NavController, onBack: () -> Unit = { nav.popBackStack() }, actions: @Composable RowScope.() -> Unit = {}) {
    ViewerBar(title, onBack, actions)
}

@Composable
private fun ViewerBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(title = { Text(title, maxLines = 1) },
        navigationIcon = { IconButton(onBack) { Icon(Icons.Rounded.ArrowBack, "Back") } },
        actions = actions)
}

// ---------------- PDF ----------------
@Composable
fun PdfScreen(path: String, nav: NavController) {
    val renderer = remember(path) { runCatching { PdfRenderer(ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)) }.getOrNull() }
    DisposableEffect(renderer) { onDispose { runCatching { renderer?.close() } } }
    val mutex = remember { Mutex() }
    var night by remember { mutableStateOf(false) }
    var goto by remember { mutableStateOf("") }
    var scale by remember { mutableFloatStateOf(1f) }
    var rotation by remember { mutableIntStateOf(0) }   // 0, 90, 180, 270
    val list = rememberLazyListState()
    val hScroll = rememberScrollState()
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var zoomGen by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val invert = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))
    // re-render sharper when zoomed in (1x / 2x bitmap), capped for memory
    val renderBucket = if (scale > 1.4f) 2 else 1

    /**
     * Zoom keeping the content point under [prevFocal] under [focal] afterwards
     * (pinch centroid / double-tap point / viewport centre for buttons).
     * The old code only widened the page image inside a fresh horizontal scroll
     * at position 0, so every zoom flew to the top-left corner. Here the page
     * list itself is viewport*scale wide inside one shared horizontal scroll,
     * and both scroll positions are re-anchored around the focal point:
     *   x: scroll' = (scroll + prevFocal.x) * r - focal.x   (r = new/old scale)
     *   y: the page under prevFocal.y and the fraction down that page stay put.
     * At scale 1 both scrolls clamp to 0, so the page is centred/full-width.
     */
    fun zoomTo(newScaleRaw: Float, focal: Offset, prevFocal: Offset = focal) {
        val old = scale
        val new = newScaleRaw.coerceIn(1f, 4f)
        if (new == old || viewport.width == 0) { scale = new; return }
        val r = new / old
        val targetX = ((hScroll.value + prevFocal.x) * r - focal.x).toInt()
            .coerceIn(0, (viewport.width * (new - 1f)).toInt().coerceAtLeast(0))
        val anchor = list.layoutInfo.visibleItemsInfo
            .firstOrNull { prevFocal.y < it.offset + it.size }
            ?: list.layoutInfo.visibleItemsInfo.lastOrNull()
        val anchorIndex = anchor?.index
        val anchorFraction = if (anchor != null && anchor.size > 0)
            ((prevFocal.y - anchor.offset) / anchor.size).coerceIn(0f, 1f) else 0f
        val anchorNewSize = (anchor?.size ?: 0) * r
        val anchorScrollOffset = (anchorFraction * anchorNewSize - focal.y).toInt()
        scale = new
        val gen = ++zoomGen
        scope.launch {
            // Wait one frame so the wider/narrower list has relaid out, then
            // restore the anchored scroll positions (latest pinch step wins).
            withFrameNanos { }
            if (gen != zoomGen) return@launch
            runCatching { hScroll.scrollTo(targetX) }
            if (anchorIndex != null && gen == zoomGen)
                runCatching { list.scrollToItem(anchorIndex, anchorScrollOffset) }
        }
    }
    fun zoomCentre(newScale: Float) {
        val c = Offset(viewport.width / 2f, viewport.height / 2f)
        zoomTo(newScale, c)
    }



    Column(Modifier.fillMaxSize()) {
        ViewerBar(File(path).name, nav) {
            IconButton({ zoomCentre(scale - 0.5f) }, enabled = scale > 1f) {
                Icon(Icons.Rounded.ZoomOut, "Zoom out")
            }
            IconButton({ zoomCentre(scale + 0.5f) }, enabled = scale < 4f) {
                Icon(Icons.Rounded.ZoomIn, "Zoom in")
            }
            IconButton({ rotation = (rotation + 90) % 360 }) {
                Icon(Icons.Rounded.RotateRight, "Rotate")
            }
            IconButton({ night = !night }) { Icon(Icons.Rounded.DarkMode, "Night mode") }
        }
        if (renderer == null) { Text("Cannot open this PDF", Modifier.padding(16.dp)); return@Column }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${list.firstVisibleItemIndex + 1} / ${renderer.pageCount}")
            Spacer(Modifier.width(12.dp))
            OutlinedTextField(goto, { goto = it.filter(Char::isDigit) }, label = { Text("Go to page") }, singleLine = true, modifier = Modifier.width(140.dp))
            TextButton({ goto.toIntOrNull()?.let { p -> scope.launch { list.animateScrollToItem((p - 1).coerceIn(0, renderer.pageCount - 1)) } } }) { Text("Go") }
            if (scale > 1f) {
                Spacer(Modifier.weight(1f))
                Text("${(scale * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                TextButton({ zoomCentre(1f) }) { Text("Reset") }
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .background(if (night) Color.Black else Color.DarkGray)
                .onSizeChanged { viewport = it }
                .pdfZoomGestures(
                    onPinch = { centroid, prevCentroid, factor ->
                        zoomTo(scale * factor, centroid, prevCentroid)
                    },
                    onDoubleTap = { pos -> zoomTo(if (scale > 1f) 1f else 2.5f, pos) }
                )
        ) {
            // One shared horizontal scroll for the whole page list: zooming
            // widens the list and zoomTo() re-anchors both scrolls on the
            // focal point instead of snapping to the top-left corner.
            Box(Modifier.fillMaxSize().horizontalScroll(hScroll)) {
            LazyColumn(
                state = list,
                modifier = Modifier.width(this@BoxWithConstraints.maxWidth * scale).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(renderer.pageCount) { i ->
                    val bmp by produceState<Bitmap?>(null, i, rotation, renderBucket) {
                        value = withContext(Dispatchers.IO) {
                            mutex.withLock {
                                runCatching {
                                    renderer.openPage(i).use { pg ->
                                        val w = 1080 * renderBucket
                                        val h = (w.toFloat() / pg.width * pg.height).toInt().coerceAtLeast(1)
                                        val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                                            b.eraseColor(AColor.WHITE)
                                            pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        }
                                        if (rotation == 0) raw else {
                                            val m = Matrix().apply { postRotate(rotation.toFloat()) }
                                            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                                                .also { if (it !== raw) raw.recycle() }
                                        }
                                    }
                                }.getOrNull()
                            }
                        }
                    }
                    bmp?.let {
                        Image(
                            it.asImageBitmap(), null,
                            Modifier.fillMaxWidth(),
                            contentScale = ContentScale.FillWidth,
                            colorFilter = if (night) invert else null
                        )
                    } ?: Box(Modifier.fillMaxWidth().height(400.dp), Alignment.Center) { CircularProgressIndicator() }
                }
            }
            }
            Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.55f),
                contentColor = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .navigationBarsPadding().padding(bottom = 18.dp)
            ) {
                Text(
                    "${list.firstVisibleItemIndex + 1} / ${renderer.pageCount}",
                    Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

/**
 * Pinch-to-zoom + double-tap for the PDF list, without stealing one-finger scrolling:
 * single-finger drags are left alone (the list scrolls), two-finger pinches change the
 * scale, and a quick double tap toggles zoom.
 */
private fun Modifier.pdfZoomGestures(
    onPinch: (centroid: Offset, prevCentroid: Offset, factor: Float) -> Unit,
    onDoubleTap: (Offset) -> Unit
): Modifier = pointerInput(Unit) {
    var lastTapTime = 0L
    var lastTapPos = Offset.Zero
    var downTime = 0L
    var downPos = Offset.Zero
    var pinchDist = 0f
    var prevCentroid = Offset.Zero
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.filter { it.pressed }
            when {
                pressed.size >= 2 -> {
                    val d = (pressed[0].position - pressed[1].position).getDistance()
                    val centroid = Offset(
                        pressed.sumOf { it.position.x.toDouble() }.toFloat() / pressed.size,
                        pressed.sumOf { it.position.y.toDouble() }.toFloat() / pressed.size
                    )
                    if (pinchDist > 0f && d > 0f) {
                        onPinch(centroid, prevCentroid, d / pinchDist)
                        pressed.forEach { it.consume() }
                    }
                    pinchDist = d
                    prevCentroid = centroid
                }
                pressed.size == 1 -> {
                    pinchDist = 0f
                    val c = pressed[0]
                    if (!c.previousPressed) {
                        downTime = c.uptimeMillis
                        downPos = c.position
                    }
                }
                else -> {
                    pinchDist = 0f
                    val c = event.changes.firstOrNull()
                    if (c != null && c.previousPressed && !c.pressed) {
                        val quick = c.uptimeMillis - downTime < 250
                        val still = (c.position - downPos).getDistance() < 40f
                        if (quick && still) {
                            val now = c.uptimeMillis
                            if (now - lastTapTime < 350 && (c.position - lastTapPos).getDistance() < 120f) {
                                onDoubleTap(c.position)
                                lastTapTime = 0L
                            } else {
                                lastTapTime = now
                                lastTapPos = c.position
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Text / code editor ----------------
// MP Manager-style editor, reimplemented in VaultX's own code: syntax
// highlighting (own single-pass tokenizer, no library), line numbers that
// stay aligned under word wrap, current-line highlight, bracket matching,
// indent guides, find/replace (match-case / whole-word) with next/previous,
// undo/redo, word wrap, font size, go-to-line[:col] and a status strip.
// Syntax spans are tokenized once per text change (not per cursor move) and
// capped by size; find/current-line/bracket overlays still work past the cap
// and with highlighting off, so large files stay responsive.

private data class EditorPalette(
    val keyword: Color, val string: Color, val comment: Color,
    val number: Color, val type: Color, val tag: Color, val function: Color,
    val currentLine: Color, val findBg: Color, val bracketBg: Color,
    val unmatchedBg: Color, val guide: Color
)

private enum class TokKind { KEYWORD, STRING, COMMENT, NUMBER, TYPE, TAG, FUNCTION }
private data class TokSpan(val start: Int, val end: Int, val kind: TokKind)

private fun editorLanguage(ext: String, fileName: String = ""): String {
    when (fileName.lowercase()) {
        "dockerfile" -> return "Dockerfile"
        "makefile", "gnumakefile" -> return "Makefile"
        ".gitignore", ".dockerignore" -> return "Config"
    }
    return when (ext.lowercase()) {
        "kt", "kts", "kotlin" -> "Kotlin"; "java" -> "Java"
        "js", "mjs", "cjs", "javascript" -> "JavaScript"
        "ts", "tsx", "jsx", "typescript" -> "TypeScript"
        "py", "pyw", "python" -> "Python"; "html", "htm", "xhtml", "vue", "svelte" -> "HTML"
        "css", "scss", "sass", "less" -> "CSS"; "xml", "svg", "axml" -> "XML"
        "json", "jsonc", "har", "geojson" -> "JSON"
        "md", "markdown" -> "Markdown"; "sh", "bash", "zsh", "shell" -> "Shell"
        "yml", "yaml" -> "YAML"
        "ini", "cfg", "conf", "properties", "prop", "toml", "env", "service", "fstab", "rc" -> "Config"
        "c", "h" -> "C"; "cpp", "cc", "cxx", "hpp", "hxx", "hh", "c++" -> "C++"
        "rs", "rust" -> "Rust"; "go", "golang" -> "Go"
        "php" -> "PHP"; "rb", "ruby" -> "Ruby"; "sql" -> "SQL"; "gradle" -> "Gradle"
        "lua" -> "Lua"; "dart" -> "Dart"; "swift" -> "Swift"; "smali" -> "Smali"
        "scala" -> "Scala"; "groovy" -> "Groovy"; "pl", "pm", "perl" -> "Perl"
        "r" -> "R"; "dockerfile" -> "Dockerfile"; "makefile" -> "Makefile"
        else -> "Text"
    }
}

private val KEYWORDS = mapOf(
    "Kotlin" to "fun val var class object interface companion init constructor if else when for while do return break continue import package private public protected internal override suspend inline data sealed enum try catch finally throw as is in out by lazy lateinit vararg reified typealias get set field it this super null true false where crossinline noinline operator infix external abstract final open lateinit tailrec const annotation value",
    "Java" to "class interface enum extends implements public private protected static final void int long double float boolean char byte short if else for while do return break continue new this super import package try catch finally throw throws instanceof synchronized volatile transient abstract native strictfp var record sealed permits yield null true false",
    "JavaScript" to "function const let var if else for while do return break continue new class extends super this import export from default async await yield try catch finally throw switch case typeof instanceof in of delete void null undefined true false static get set",
    "TypeScript" to "function const let var if else for while do return break continue new class extends super this import export from default async await yield try catch finally throw switch case typeof instanceof in of delete void interface type enum implements public private protected readonly abstract as keyof namespace declare null undefined true false string number boolean any unknown never",
    "Python" to "def class if elif else for while return break continue import from as pass lambda with try except finally raise yield async await global nonlocal assert del in is not and or None True False self print",
    "C" to "int long short char float double void unsigned signed struct union enum typedef static const volatile extern if else for while do return break continue switch case default sizeof goto NULL restrict inline _Bool",
    "C++" to "class struct public private protected virtual override final template typename namespace using new delete this if else for while do return break continue switch case default const static void int long double float bool char auto nullptr true false try catch throw constexpr noexcept static_cast dynamic_cast reinterpret_cast const_cast friend operator explicit mutable inline typedef enum union sizeof",
    "Rust" to "fn let mut struct enum impl trait pub use mod match if else for while loop return break continue in ref move async await dyn where const static unsafe extern crate type as self Self true false",
    "Go" to "func var const type struct interface map chan go defer select if else for range return break continue switch case default fallthrough goto import package nil true false",
    "PHP" to "function class public private protected static if else elseif foreach while do return break continue new echo try catch finally throw namespace use as extends implements interface trait abstract final const var global instanceof match fn null true false",
    "Ruby" to "def end class module if elsif else unless while until for return break next begin rescue ensure raise require include attr_accessor attr_reader attr_writer nil true false self yield lambda proc then do case when",
    "Shell" to "if then else elif fi for while until do done case esac function return break continue exit echo export local readonly set shift in select time coproc",
    "SQL" to "SELECT FROM WHERE INSERT INTO VALUES UPDATE SET DELETE CREATE TABLE DROP ALTER JOIN LEFT RIGHT INNER OUTER FULL CROSS ON GROUP BY ORDER LIMIT OFFSET AND OR NOT NULL PRIMARY KEY INDEX VIEW AS DISTINCT HAVING UNION ALL CASE WHEN THEN ELSE END BETWEEN LIKE IN IS EXISTS",
    "Gradle" to "plugins dependencies implementation api compileOnly runtimeOnly testImplementation testRuntimeOnly android kotlin java application id version repositories mavenCentral google gradlePluginPortal buildscript ext classpath",
    "Lua" to "and break do else elseif end false for function goto if in local nil not or repeat return then true until while",
    "Dart" to "class extends implements with mixin abstract final sealed base interface enum typedef extension import export library part show hide if else for while do return break continue switch case default try catch finally throw rethrow new const final var late required this super null true false async await yield sync get set operator external factory static void int double bool num dynamic",
    "Swift" to "class struct enum protocol extension func var let if else guard switch case default for while repeat return break continue import public private fileprivate internal open final override static weak lazy mutating nonmutating inout throws throw try catch defer do as is nil true false self Self super init deinit subscript typealias associatedtype where some any async await actor",
    "Scala" to "class object trait extends with def val var if else for while do return import package private protected override implicit lazy sealed abstract final case match try catch finally throw new this super null true false type given enum export inline opaque using",
    "Groovy" to "class interface enum extends implements public private protected static final void int long double float boolean char if else for while do return break continue new this super import package try catch finally throw throws instanceof def var trait in as null true false",
    "Perl" to "sub my our local if elsif else unless while until for foreach return last next redo use package require print say given when default state",
    "R" to "if else for while repeat break next function return in TRUE FALSE NULL NA NaN Inf",
    "Dockerfile" to "FROM RUN CMD COPY ADD ENTRYPOINT ENV ARG WORKDIR EXPOSE VOLUME USER LABEL MAINTAINER HEALTHCHECK SHELL STOPSIGNAL ONBUILD",
    "Makefile" to "ifeq ifneq ifdef ifndef else endif include export unexport override define endef"
)

// Split once at class-load, not on every highlight pass.
private val KEYWORD_SETS: Map<String, Set<String>> =
    KEYWORDS.mapValues { it.value.split(' ').toSet() }

private val HASH_COMMENT_LANGS =
    setOf("Python", "Shell", "Ruby", "PHP", "Perl", "R", "Dockerfile", "Makefile")
private val CHAR_LANGS = setOf("Kotlin", "Java", "C", "C++", "Rust", "Go", "Scala", "Groovy")
private val SQUOTE_STRING_LANGS = setOf(
    "JavaScript", "TypeScript", "Python", "PHP", "Ruby", "Shell", "SQL",
    "Lua", "Dart", "Gradle", "Dockerfile", "Makefile", "Perl", "R", "Groovy"
)
private val SLASH_COMMENT_LANGS = setOf(
    "Kotlin", "Java", "JavaScript", "TypeScript", "C", "C++", "Rust", "Go",
    "PHP", "Dart", "Swift", "Scala", "Groovy", "Gradle"
)
private val BLOCK_COMMENT_LANGS = SLASH_COMMENT_LANGS + "SQL"
private val NESTED_BLOCK_LANGS = setOf("Kotlin", "Rust", "Scala")
private val TRIPLE_QUOTE_LANGS =
    setOf("Python", "Kotlin", "Java", "Scala", "Groovy", "Dart", "Swift")

private fun MutableList<TokSpan>.addSpan(start: Int, end: Int, kind: TokKind) {
    if (start < end) add(TokSpan(start, end, kind))
}

private fun isIdentStart(c: Char) = c.isLetter() || c == '_' || c == '$'
private fun isIdentPart(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'
private fun lineEndOf(text: String, i: Int, until: Int): Int {
    val nl = text.indexOf('\n', i)
    return if (nl < 0 || nl > until) until else nl
}

/** End (exclusive) of a quoted run starting at [start]; unterminated stops at EOL/EOF. */
private fun quotedEnd(
    text: String, start: Int, until: Int,
    escape: Boolean = true, multiline: Boolean = false, doubledQuote: Boolean = false
): Int {
    val quote = text[start]
    var i = start + 1
    while (i < until) {
        val c = text[i]
        when {
            escape && c == '\\' -> i += 2
            c == quote && doubledQuote && i + 1 < until && text[i + 1] == quote -> i += 2
            c == quote -> return i + 1
            c == '\n' && !multiline -> return i
            else -> i++
        }
    }
    return until
}

private fun tripleQuotedEnd(text: String, start: Int, until: Int, escape: Boolean): Int {
    val q = text[start]
    var i = start + 3
    while (i < until) {
        val c = text[i]
        if (escape && c == '\\') { i += 2; continue }
        if (c == q && i + 2 < until && text[i + 1] == q && text[i + 2] == q) return i + 3
        i++
    }
    return until
}

private fun isTripleQuote(text: String, i: Int, until: Int): Boolean =
    i + 2 < until && (text[i] == '"' || text[i] == '\'') &&
        text[i + 1] == text[i] && text[i + 2] == text[i]

/** If a comment or string starts at [i], its end; otherwise -1. Used to skip
 *  over literal text while matching brackets / interpolations. */
private fun skipLiteral(text: String, i: Int, until: Int, lang: String, depth: Int): Int {
    if (i >= until || depth > 24) return -1
    val c = text[i]
    if (c == '/' && i + 1 < until && text[i + 1] == '/' && lang in SLASH_COMMENT_LANGS)
        return lineEndOf(text, i, until)
    if (c == '/' && i + 1 < until && text[i + 1] == '*' && lang in BLOCK_COMMENT_LANGS)
        return blockCommentEnd(text, i, until, lang in NESTED_BLOCK_LANGS)
    if (c == '#' && lang in HASH_COMMENT_LANGS && !(lang == "PHP" && i + 1 < until && text[i + 1] == '['))
        return lineEndOf(text, i, until)
    if ((lang == "SQL" || lang == "Lua") && c == '-' && i + 1 < until && text[i + 1] == '-')
        return if (lang == "Lua") luaLongBracketEnd(text, i + 2, until) ?: lineEndOf(text, i, until)
               else lineEndOf(text, i, until)
    if (c == '"' || c == '\'' || c == '`') return stringEnd(text, i, until, lang, depth)
    if (lang == "Lua" && c == '[') luaLongBracketEnd(text, i, until)?.let { return it }
    return -1
}

private fun blockCommentEnd(text: String, start: Int, until: Int, nested: Boolean): Int {
    var i = start + 2
    var depth = 1
    while (i < until) {
        if (nested && text.startsWith("/*", i)) { depth++; i += 2; continue }
        if (text.startsWith("*/", i)) {
            depth--; i += 2
            if (depth == 0) return i
            continue
        }
        i++
    }
    return until // unterminated: comment runs to EOF, as in real parsers
}

/** Lua long bracket [[...]] / [=[...]=] starting at [start], or null. */
private fun luaLongBracketEnd(text: String, start: Int, until: Int): Int? {
    if (start >= until || text[start] != '[') return null
    var i = start + 1
    var level = 0
    while (i < until && text[i] == '=') { level++; i++ }
    if (i >= until || text[i] != '[') return null
    val close = "]" + "=".repeat(level) + "]"
    val idx = text.indexOf(close, i + 1)
    return if (idx < 0 || idx + close.length > until) until else idx + close.length
}

/** End of the string/template/char literal whose quote is at [start]. */
private fun stringEnd(text: String, start: Int, until: Int, lang: String, depth: Int): Int {
    val q = text[start]
    if (isTripleQuote(text, start, until) && lang in TRIPLE_QUOTE_LANGS)
        return tripleQuotedEnd(text, start, until, escape = lang != "Kotlin")
    return when {
        q == '`' && (lang == "JavaScript" || lang == "TypeScript") ->
            templateEnd(text, start, until, lang, depth)
        q == '`' && lang == "Go" -> quotedEnd(text, start, until, escape = false, multiline = true)
        q == '`' -> quotedEnd(text, start, until, escape = false) // Kotlin/SQL backtick name, shell subst
        q == '"' && lang in setOf("Kotlin", "Dart", "Swift", "Ruby", "PHP", "Shell", "Groovy", "Gradle") ->
            interpolatedEnd(text, start, until, lang, depth)
        q == '\'' && lang == "Dart" -> interpolatedEnd(text, start, until, lang, depth)
        q == '\'' && lang in CHAR_LANGS -> charLiteralEnd(text, start, until) ?: (start + 1)
        q == '\'' && lang == "SQL" ->
            quotedEnd(text, start, until, escape = false, doubledQuote = true)
        q == '\'' && lang == "Shell" -> quotedEnd(text, start, until, escape = false)
        else -> quotedEnd(text, start, until)
    }
}

/** Char literal 'a' / '\n' / 'é', or null when this quote is not one
 *  (e.g. a Rust lifetime 'a or a stray apostrophe). */
private fun charLiteralEnd(text: String, start: Int, until: Int): Int? {
    if (start + 1 >= until) return null
    if (text[start + 1] == '\\') {
        var i = start + 2
        val limit = minOf(until, start + 14)
        while (i < limit && text[i] != '\n') {
            if (text[i] == '\'') return i + 1
            i++
        }
        return null
    }
    return if (start + 2 < until && text[start + 2] == '\'' && text[start + 1] != '\n')
        start + 3 else null
}

private fun templateEnd(text: String, start: Int, until: Int, lang: String, depth: Int): Int {
    var i = start + 1
    while (i < until) {
        when {
            text[i] == '\\' -> i += 2
            text[i] == '`' -> return i + 1
            text[i] == '$' && i + 1 < until && text[i + 1] == '{' -> {
                val close = matchingDelimiter(text, i + 1, until, lang, '{', '}', depth + 1)
                i = if (close < until) close + 1 else until
            }
            else -> i++
        }
    }
    return until
}

/** End of a "..." string that may contain $var / ${...} / #{...} / \(...) holes. */
private fun interpolatedEnd(text: String, start: Int, until: Int, lang: String, depth: Int): Int {
    val q = text[start]
    var i = start + 1
    while (i < until) {
        val c = text[i]
        when {
            c == '\\' && lang == "Swift" && i + 1 < until && text[i + 1] == '(' -> {
                val close = matchingDelimiter(text, i + 1, until, lang, '(', ')', depth + 1)
                i = if (close < until) close + 1 else until
            }
            c == '\\' -> i += 2
            c == q -> return i + 1
            c == '\n' -> return i
            (c == '$' || (c == '#' && lang == "Ruby")) &&
                i + 1 < until && text[i + 1] == '{' -> {
                val close = matchingDelimiter(text, i + 1, until, lang, '{', '}', depth + 1)
                i = if (close < until) close + 1 else until
            }
            c == '{' && lang == "PHP" && i + 1 < until && text[i + 1] == '$' -> {
                val close = matchingDelimiter(text, i, until, lang, '{', '}', depth + 1)
                i = if (close < until) close + 1 else until
            }
            else -> i++
        }
    }
    return until
}

/** Index of the delimiter matching the one at [open], skipping strings and
 *  comments; [until] when unmatched. */
private fun matchingDelimiter(
    text: String, open: Int, until: Int, lang: String,
    openChar: Char, closeChar: Char, depth: Int = 0
): Int {
    var i = open
    var level = 0
    while (i < until) {
        val skip = skipLiteral(text, i, until, lang, depth)
        if (skip > i) { i = skip; continue }
        when (text[i]) {
            openChar -> level++
            closeChar -> { level--; if (level == 0) return i }
        }
        i++
    }
    return until
}

/** Emits STRING spans for the literal parts of an interpolated string/template
 *  and tokenizes each ${...} / #{...} / \(...) hole as code. Returns its end. */
private fun scanInterpolated(
    text: String, lang: String, start: Int, until: Int,
    out: MutableList<TokSpan>, depth: Int
): Int {
    val q = text[start]
    var seg = start
    var i = start + 1
    fun hole(braceOpen: Int, openChar: Char, closeChar: Char, segEnd: Int): Int {
        out.addSpan(seg, segEnd, TokKind.STRING)
        val close = matchingDelimiter(text, braceOpen, until, lang, openChar, closeChar, depth + 1)
        if (depth < 16) scanCode(text, lang, braceOpen + 1, minOf(close, until), out, depth + 1)
        seg = minOf(close, until)
        return if (close < until) close + 1 else until
    }
    while (i < until) {
        val c = text[i]
        when {
            c == '\\' && lang == "Swift" && i + 1 < until && text[i + 1] == '(' ->
                i = hole(i + 1, '(', ')', i + 2)
            c == '\\' -> i += 2
            c == q -> { out.addSpan(seg, i + 1, TokKind.STRING); return i + 1 }
            c == '\n' && q != '`' -> { out.addSpan(seg, i, TokKind.STRING); return i }
            (c == '$' || (c == '#' && lang == "Ruby")) &&
                i + 1 < until && text[i + 1] == '{' ->
                i = hole(i + 1, '{', '}', i + 2)
            c == '{' && lang == "PHP" && i + 1 < until && text[i + 1] == '$' ->
                i = hole(i, '{', '}', i + 1)
            c == '$' && lang in setOf("Kotlin", "Dart", "PHP", "Shell") &&
                i + 1 < until && isIdentStart(text[i + 1]) -> {
                var j = i + 1
                while (j < until && isIdentPart(text[j])) j++
                out.addSpan(seg, i, TokKind.STRING)
                out.addSpan(i, j, TokKind.TAG)
                seg = j; i = j
            }
            else -> i++
        }
    }
    out.addSpan(seg, until, TokKind.STRING)
    return until
}

/** Python string with optional f/r/b prefix already consumed up to [quoteAt];
 *  [spanStart] includes the prefix. f-string holes are tokenized as code. */
private fun scanPythonString(
    text: String, spanStart: Int, quoteAt: Int, until: Int,
    out: MutableList<TokSpan>, depth: Int, isF: Boolean, raw: Boolean
): Int {
    val triple = isTripleQuote(text, quoteAt, until)
    if (!isF) {
        val end = if (triple) tripleQuotedEnd(text, quoteAt, until, escape = !raw)
                  else quotedEnd(text, quoteAt, until, escape = !raw)
        out.addSpan(spanStart, end, TokKind.STRING)
        return end
    }
    val q = text[quoteAt]
    var seg = spanStart
    var i = quoteAt + if (triple) 3 else 1
    while (i < until) {
        val c = text[i]
        when {
            !raw && c == '\\' -> i += 2
            triple && c == q && i + 2 < until && text[i + 1] == q && text[i + 2] == q -> {
                out.addSpan(seg, i + 3, TokKind.STRING); return i + 3
            }
            !triple && c == q -> { out.addSpan(seg, i + 1, TokKind.STRING); return i + 1 }
            !triple && c == '\n' -> { out.addSpan(seg, i, TokKind.STRING); return i }
            c == '{' && i + 1 < until && text[i + 1] == '{' -> i += 2
            c == '}' && i + 1 < until && text[i + 1] == '}' -> i += 2
            c == '{' -> {
                out.addSpan(seg, i + 1, TokKind.STRING)
                val close = matchingDelimiter(text, i, until, "Python", '{', '}', depth + 1)
                if (depth < 16) scanCode(text, "Python", i + 1, minOf(close, until), out, depth + 1)
                seg = minOf(close, until)
                i = if (close < until) close + 1 else until
            }
            else -> i++
        }
    }
    out.addSpan(seg, until, TokKind.STRING)
    return until
}

private fun scanNumber(text: String, start: Int, until: Int): Int {
    var i = start
    if (text.startsWith("0x", i) || text.startsWith("0X", i) ||
        text.startsWith("0b", i) || text.startsWith("0B", i) ||
        text.startsWith("0o", i) || text.startsWith("0O", i)) {
        i += 2
        while (i < until && (text[i].isLetterOrDigit() || text[i] == '_')) i++
        return i
    }
    while (i < until && (text[i].isDigit() || text[i] == '_')) i++
    if (i < until && text[i] == '.' && i + 1 < until && text[i + 1].isDigit()) {
        i++
        while (i < until && (text[i].isDigit() || text[i] == '_')) i++
    }
    if (i < until && (text[i] == 'e' || text[i] == 'E')) {
        var j = i + 1
        if (j < until && (text[j] == '+' || text[j] == '-')) j++
        if (j < until && text[j].isDigit()) {
            i = j
            while (i < until && (text[i].isDigit() || text[i] == '_')) i++
        }
    }
    while (i < until && text[i].isLetter()) i++ // suffix: f, L, u, ll, n, j, dp...
    return i
}

/** Single-pass code tokenizer. Strings/comments are consumed whole, so a
 *  comment marker inside a string (or a quote inside a comment) can never
 *  start a phantom token — the classic regex-pass failure. */
private fun scanCode(
    text: String, lang: String, from: Int, until: Int,
    out: MutableList<TokSpan>, depth: Int = 0
) {
    val keywords = KEYWORD_SETS[lang] ?: emptySet()
    val upperKeywords = lang == "SQL" || lang == "Dockerfile"
    var i = from
    var prevSig = ' '          // last significant char category ('a' = value-like)
    var prevWord = ""
    var atLineStart = true     // only whitespace so far on this line
    while (i < until) {
        val c = text[i]
        if (c == '\n') { i++; atLineStart = true; continue }
        if (c.isWhitespace()) { i++; continue }
        val lineStart = atLineStart
        atLineStart = false

        // Shebang
        if (i == 0 && c == '#' && i + 1 < until && text[i + 1] == '!') {
            val e = lineEndOf(text, i, until)
            out.addSpan(i, e, TokKind.COMMENT); i = e; continue
        }
        // Ruby =begin/=end block comment
        if (lang == "Ruby" && lineStart && text.startsWith("=begin", i)) {
            var e = lineEndOf(text, i, until)
            while (e < until) {
                val next = e + 1
                val le = lineEndOf(text, next, until)
                if (text.startsWith("=end", next)) { e = le; break }
                e = le
            }
            out.addSpan(i, e, TokKind.COMMENT); i = e; continue
        }
        // Comments
        if (c == '/' && i + 1 < until && text[i + 1] == '/' && lang in SLASH_COMMENT_LANGS) {
            val e = lineEndOf(text, i, until)
            out.addSpan(i, e, TokKind.COMMENT); i = e; continue
        }
        if (c == '/' && i + 1 < until && text[i + 1] == '*' && lang in BLOCK_COMMENT_LANGS) {
            val e = blockCommentEnd(text, i, until, lang in NESTED_BLOCK_LANGS)
            out.addSpan(i, e, TokKind.COMMENT); i = e; prevSig = ' '; continue
        }
        if (c == '#' && lang in HASH_COMMENT_LANGS) {
            // Shell: '#' only starts a comment at a word boundary (a#b is a word);
            // PHP 8 attributes #[...] are code, handled below.
            val shellWord = lang == "Shell" && i > from &&
                !text[i - 1].isWhitespace() && text[i - 1] !in ";|&("
            if (!shellWord && !(lang == "PHP" && i + 1 < until && text[i + 1] == '[')) {
                val e = lineEndOf(text, i, until)
                out.addSpan(i, e, TokKind.COMMENT); i = e; continue
            }
        }
        if ((lang == "SQL" || lang == "Lua") && c == '-' && i + 1 < until && text[i + 1] == '-') {
            if (lang == "Lua") {
                val e = luaLongBracketEnd(text, i + 2, until) ?: lineEndOf(text, i, until)
                out.addSpan(i, e, TokKind.COMMENT); i = e; continue
            }
            // SQL: require a space/control after -- so a--b stays arithmetic
            if (i + 2 >= until || text[i + 2].isWhitespace()) {
                val e = lineEndOf(text, i, until)
                out.addSpan(i, e, TokKind.COMMENT); i = e; continue
            }
        }
        // C/C++ preprocessor line
        if (c == '#' && lineStart && (lang == "C" || lang == "C++")) {
            val e = lineEndOf(text, i, until)
            out.addSpan(i, e, TokKind.TAG); i = e; prevSig = ' '; continue
        }
        // Rust/PHP attribute #[...]
        if (c == '#' && i + 1 < until && text[i + 1] == '[' && (lang == "Rust" || lang == "PHP")) {
            val close = matchingDelimiter(text, i + 1, until, lang, '[', ']', depth + 1)
            out.addSpan(i, minOf(i + 2, until), TokKind.TAG)
            if (depth < 16) scanCode(text, lang, i + 2, minOf(close, until), out, depth + 1)
            if (close < until) out.addSpan(close, close + 1, TokKind.TAG)
            i = if (close < until) close + 1 else until
            prevSig = ' '; prevWord = ""; continue
        }
        // Lua long string
        if (lang == "Lua" && c == '[') {
            val e = luaLongBracketEnd(text, i, until)
            if (e != null) {
                out.addSpan(i, e, TokKind.STRING); i = e; prevSig = 'a'; prevWord = ""; continue
            }
        }
        // Annotation / decorator @Name(.Name)*
        if (c == '@' && i + 1 < until && isIdentStart(text[i + 1])) {
            var j = i + 1
            while (j < until && (isIdentPart(text[j]) || text[j] == '.')) j++
            out.addSpan(i, j, TokKind.TAG); i = j; prevSig = ' '; prevWord = ""; continue
        }
        // Strings / templates / char literals
        if (c == '"' || c == '\'' || c == '`') {
            if (c == '\'' && lang in CHAR_LANGS && charLiteralEnd(text, i, until) == null) {
                i++; prevSig = '\''; prevWord = ""; continue // lifetime / apostrophe
            }
            if (c == '\'' && lang !in CHAR_LANGS && lang !in SQUOTE_STRING_LANGS) {
                i++; prevSig = '\''; prevWord = ""; continue
            }
            val e = when {
                c == '`' && (lang == "JavaScript" || lang == "TypeScript") ->
                    scanInterpolated(text, lang, i, until, out, depth)
                c == '"' && lang in setOf("Kotlin", "Dart", "Swift", "Ruby", "PHP", "Shell", "Groovy", "Gradle") &&
                    !isTripleQuote(text, i, until) ->
                    scanInterpolated(text, lang, i, until, out, depth)
                c == '\'' && lang == "Dart" && !isTripleQuote(text, i, until) ->
                    scanInterpolated(text, lang, i, until, out, depth)
                c == '"' && lang == "Python" ->
                    scanPythonString(text, i, i, until, out, depth, isF = false, raw = false)
                c == '\'' && lang == "Python" ->
                    scanPythonString(text, i, i, until, out, depth, isF = false, raw = false)
                else -> {
                    val end = stringEnd(text, i, until, lang, depth)
                    // Backtick-quoted names are identifiers, not strings
                    val kind = if (c == '`' && lang != "Go" && lang != "Shell") TokKind.TYPE
                               else TokKind.STRING
                    out.addSpan(i, end, kind); end
                }
            }
            i = maxOf(e, i + 1); prevSig = 'a'; prevWord = ""; continue
        }
        // Numbers (including .5)
        if (c.isDigit() || (c == '.' && i + 1 < until && text[i + 1].isDigit() && prevSig != 'a')) {
            val e = scanNumber(text, i, until)
            out.addSpan(i, e, TokKind.NUMBER); i = e; prevSig = 'a'; prevWord = ""; continue
        }
        // JS/TS regex literal vs division: only where a value cannot precede it
        if (c == '/' && (lang == "JavaScript" || lang == "TypeScript") &&
            (prevSig in " (,=:[!&|?{};+-*%<>^~" || prevWord in REGEX_AFTER_WORDS)) {
            var j = i + 1
            var inClass = false
            var closed = false
            while (j < until && text[j] != '\n') {
                when {
                    text[j] == '\\' -> j++
                    text[j] == '[' -> inClass = true
                    text[j] == ']' -> inClass = false
                    text[j] == '/' && !inClass -> { closed = true; break }
                }
                j++
            }
            if (closed) {
                j++
                while (j < until && text[j].isLetter()) j++ // flags
                out.addSpan(i, j, TokKind.STRING); i = j; prevSig = 'a'; prevWord = ""; continue
            }
        }
        // Identifiers / keywords / prefixed strings
        if (isIdentStart(c)) {
            var j = i
            while (j < until && isIdentPart(text[j])) j++
            val word = text.substring(i, j)
            // Prefixed literals: Python f""/r'', Rust r#""/b"", C++ R"()"/u8"", Dart r''
            val prefixed = scanPrefixedString(text, lang, i, j, word, until, out, depth)
            if (prefixed > j) { i = prefixed; prevSig = 'a'; prevWord = ""; continue }
            when {
                (if (upperKeywords) word.uppercase() else word) in keywords ->
                    out.addSpan(i, j, TokKind.KEYWORD)
                (lang == "PHP" || lang == "Shell") && word.startsWith("$") && word.length > 1 ->
                    out.addSpan(i, j, TokKind.TAG)
                else -> {
                    var k = j
                    while (k < until && (text[k] == ' ' || text[k] == '\t')) k++
                    when {
                        k < until && text[k] == '(' -> out.addSpan(i, j, TokKind.FUNCTION)
                        word.length > 1 && word.all { it.isUpperCase() || it.isDigit() || it == '_' } ->
                            out.addSpan(i, j, TokKind.TAG)
                        word.first().isUpperCase() -> out.addSpan(i, j, TokKind.TYPE)
                    }
                }
            }
            prevWord = word; prevSig = 'a'; i = j; continue
        }
        // Postfix ++/-- keep value-like state so a following / is division
        if ((c == '+' || c == '-') && i + 1 < until && text[i + 1] == c && prevSig == 'a') {
            i += 2; prevWord = ""; continue
        }
        prevSig = c; prevWord = ""; i++
    }
}

private val REGEX_AFTER_WORDS = setOf(
    "return", "typeof", "case", "in", "of", "new", "delete", "void",
    "yield", "await", "do", "else", "instanceof"
)

/** Handles r""/f""/b""/R"delim()"/u8"" style literals. Returns end > [wordEnd]
 *  when [word] really was a prefix, otherwise -1. */
private fun scanPrefixedString(
    text: String, lang: String, start: Int, wordEnd: Int, word: String,
    until: Int, out: MutableList<TokSpan>, depth: Int
): Int {
    if (wordEnd >= until) return -1
    val next = text[wordEnd]
    when (lang) {
        "Python" -> {
            val w = word.lowercase()
            if (w in setOf("f", "fr", "rf", "r", "b", "br", "rb", "u") &&
                (next == '"' || next == '\''))
                return scanPythonString(text, start, wordEnd, until, out, depth,
                    isF = 'f' in w, raw = 'r' in w)
        }
        "Rust" -> {
            if ((word == "r" || word == "br") && (next == '"' || next == '#')) {
                var hashes = 0
                var j = wordEnd
                while (j < until && text[j] == '#') { hashes++; j++ }
                if (j < until && text[j] == '"') {
                    val close = "\"" + "#".repeat(hashes)
                    val idx = text.indexOf(close, j + 1)
                    val end = if (idx < 0 || idx + close.length > until) until
                              else idx + close.length
                    out.addSpan(start, end, TokKind.STRING); return end
                }
            }
            if (word == "b" && next == '"') {
                val end = quotedEnd(text, wordEnd, until)
                out.addSpan(start, end, TokKind.STRING); return end
            }
            if (word == "b" && next == '\'') {
                charLiteralEnd(text, wordEnd, until)?.let { end ->
                    out.addSpan(start, end, TokKind.STRING); return end
                }
            }
        }
        "C", "C++" -> {
            if (word in setOf("R", "u8R", "uR", "UR", "LR") && next == '"') {
                val open = text.indexOf('(', wordEnd + 1)
                if (open in (wordEnd + 1)..minOf(until - 1, wordEnd + 18)) {
                    val delim = text.substring(wordEnd + 1, open)
                    val close = ")" + delim + "\""
                    val idx = text.indexOf(close, open + 1)
                    val end = if (idx < 0 || idx + close.length > until) until
                              else idx + close.length
                    out.addSpan(start, end, TokKind.STRING); return end
                }
            }
            if (word in setOf("u8", "u", "U", "L") && (next == '"' || next == '\'')) {
                val end = stringEnd(text, wordEnd, until, lang, depth)
                out.addSpan(start, end, TokKind.STRING); return end
            }
        }
        "Dart" -> if (word == "r" && (next == '"' || next == '\'')) {
            val end = if (isTripleQuote(text, wordEnd, until))
                tripleQuotedEnd(text, wordEnd, until, escape = false)
            else quotedEnd(text, wordEnd, until, escape = false)
            out.addSpan(start, end, TokKind.STRING); return end
        }
        "Shell" -> if (word == "$" && next == '\'') {
            val end = quotedEnd(text, wordEnd, until, escape = true)
            out.addSpan(start, end, TokKind.STRING); return end
        }
    }
    return -1
}

/** HTML/XML: comments/CDATA consumed whole; attribute values are strings;
 *  <script>/<style> bodies are tokenized as JS/CSS (embedded languages). */
private fun scanMarkup(text: String, from: Int, until: Int, out: MutableList<TokSpan>, depth: Int) {
    var i = from
    while (i < until) {
        val lt = text.indexOf('<', i)
        if (lt < 0 || lt >= until) return
        i = lt
        when {
            text.startsWith("<!--", i) -> {
                val idx = text.indexOf("-->", i + 4)
                val e = if (idx < 0 || idx + 3 > until) until else idx + 3
                out.addSpan(i, e, TokKind.COMMENT); i = e
            }
            text.startsWith("<![CDATA[", i) -> {
                val idx = text.indexOf("]]>", i + 9)
                val e = if (idx < 0 || idx + 3 > until) until else idx + 3
                out.addSpan(i, e, TokKind.STRING); i = e
            }
            text.startsWith("<!", i) || text.startsWith("<?", i) -> {
                val gt = text.indexOf('>', i)
                val e = if (gt < 0 || gt >= until) until else gt + 1
                out.addSpan(i, e, TokKind.TAG); i = e
            }
            i + 1 < until && (text[i + 1].isLetter() || text[i + 1] == '/') -> {
                var j = i + 1
                val closing = text[j] == '/'
                if (closing) j++
                val nameStart = j
                while (j < until && (text[j].isLetterOrDigit() || text[j] in ":.-_")) j++
                val name = text.substring(nameStart, j).lowercase()
                out.addSpan(i, j, TokKind.TAG)
                var selfClosing = false
                // Attributes until '>' — quoted values may contain '>' or '<'
                while (j < until && text[j] != '>') {
                    val c = text[j]
                    when {
                        c.isWhitespace() -> j++
                        c == '/' -> { selfClosing = true; j++ }
                        c == '"' || c == '\'' -> {
                            val e = quotedEnd(text, j, until, escape = false)
                            out.addSpan(j, e, TokKind.STRING); j = e
                        }
                        else -> {
                            val aStart = j
                            while (j < until && !text[j].isWhitespace() && text[j] !in "=/>") j++
                            if (j == aStart) j++ else out.addSpan(aStart, j, TokKind.TYPE)
                            var k = j
                            while (k < until && text[k].isWhitespace()) k++
                            if (k < until && text[k] == '=') {
                                k++
                                while (k < until && text[k].isWhitespace()) k++
                                if (k < until && (text[k] == '"' || text[k] == '\'')) {
                                    val e = quotedEnd(text, k, until, escape = false)
                                    out.addSpan(k, e, TokKind.STRING); j = e
                                } else {
                                    val vStart = k
                                    while (k < until && !text[k].isWhitespace() && text[k] != '>') k++
                                    out.addSpan(vStart, k, TokKind.STRING); j = k
                                }
                            }
                        }
                    }
                }
                if (j < until && text[j] == '>') { out.addSpan(j, j + 1, TokKind.TAG); j++ }
                i = j
                if (!closing && !selfClosing && depth < 8 && (name == "script" || name == "style")) {
                    val closeTag = "</$name"
                    var idx = text.indexOf(closeTag, i, ignoreCase = true)
                    if (idx < 0 || idx > until) idx = until
                    if (name == "script") scanCode(text, "JavaScript", i, idx, out, depth + 1)
                    else scanCss(text, i, idx, out)
                    i = idx
                }
            }
            else -> i++ // stray '<' in text
        }
    }
}

private fun scanCss(text: String, from: Int, until: Int, out: MutableList<TokSpan>) {
    var i = from
    var depth = 0
    while (i < until) {
        val c = text[i]
        when {
            c.isWhitespace() -> i++
            c == '/' && i + 1 < until && text[i + 1] == '*' -> {
                val e = blockCommentEnd(text, i, until, nested = false)
                out.addSpan(i, e, TokKind.COMMENT); i = e
            }
            c == '"' || c == '\'' -> {
                val e = quotedEnd(text, i, until)
                out.addSpan(i, e, TokKind.STRING); i = e
            }
            c == '{' -> { depth++; i++ }
            c == '}' -> { depth = maxOf(0, depth - 1); i++ }
            c == '@' && i + 1 < until && (text[i + 1].isLetter() || text[i + 1] == '-') -> {
                var j = i + 1
                while (j < until && (text[j].isLetterOrDigit() || text[j] == '-')) j++
                out.addSpan(i, j, TokKind.TAG); i = j
            }
            c == '#' && i + 1 < until && text[i + 1].isLetterOrDigit() -> {
                var j = i + 1
                while (j < until && (text[j].isLetterOrDigit() || text[j] == '-')) j++
                val word = text.substring(i + 1, j)
                val isHex = word.all { it in "0123456789abcdefABCDEF" } &&
                    word.length in setOf(3, 4, 6, 8)
                out.addSpan(i, j, if (depth > 0 && isHex) TokKind.NUMBER else TokKind.TAG)
                i = j
            }
            c == '.' && i + 1 < until && (text[i + 1].isLetter() || text[i + 1] in "_-") && depth == 0 -> {
                var j = i + 1
                while (j < until && (text[j].isLetterOrDigit() || text[j] in "_-")) j++
                out.addSpan(i, j, TokKind.TAG); i = j
            }
            c.isDigit() || (c == '.' && i + 1 < until && text[i + 1].isDigit()) ||
                (c == '-' && i + 1 < until && text[i + 1].isDigit()) -> {
                var j = scanNumber(text, if (c == '-') i + 1 else i, until)
                if (j < until && text[j] == '%') j++
                out.addSpan(i, j, TokKind.NUMBER); i = j
            }
            c.isLetter() || c == '_' || c == '-' -> {
                var j = i
                while (j < until && (text[j].isLetterOrDigit() || text[j] in "_-")) j++
                var k = j
                while (k < until && (text[k] == ' ' || text[k] == '\t')) k++
                when {
                    k < until && text[k] == '(' -> out.addSpan(i, j, TokKind.FUNCTION)
                    depth > 0 && k < until && text[k] == ':' -> out.addSpan(i, j, TokKind.TYPE)
                    depth == 0 -> out.addSpan(i, j, TokKind.TAG)
                }
                i = j
            }
            else -> i++
        }
    }
}

/** JSON / YAML / INI-style config. A quoted key is coloured as a key, not
 *  overpainted as a string; '#' inside a quoted value stays a string. */
private fun scanData(text: String, lang: String, from: Int, until: Int, out: MutableList<TokSpan>) {
    var i = from
    var atLineStart = true
    while (i < until) {
        val c = text[i]
        if (c == '\n') { i++; atLineStart = true; continue }
        if (c.isWhitespace()) { i++; continue }
        val lineStart = atLineStart
        atLineStart = false
        when {
            lang != "JSON" && c == '#' &&
                (lineStart || (i > from && text[i - 1].isWhitespace())) -> {
                val e = lineEndOf(text, i, until)
                out.addSpan(i, e, TokKind.COMMENT); i = e
            }
            lang == "Config" && c == ';' && lineStart -> {
                val e = lineEndOf(text, i, until)
                out.addSpan(i, e, TokKind.COMMENT); i = e
            }
            lang == "Config" && c == '[' && lineStart -> {
                val e = lineEndOf(text, i, until)
                out.addSpan(i, e, TokKind.TAG); i = e
            }
            c == '"' || c == '\'' -> {
                val e = when {
                    c == '"' -> quotedEnd(text, i, until, escape = true)
                    lang == "YAML" -> quotedEnd(text, i, until, escape = false, doubledQuote = true)
                    else -> quotedEnd(text, i, until, escape = false)
                }
                var k = e
                while (k < until && (text[k] == ' ' || text[k] == '\t')) k++
                val isKey = k < until && (text[k] == ':' || (lang == "Config" && text[k] == '='))
                out.addSpan(i, e, if (isKey) TokKind.TYPE else TokKind.STRING)
                i = e
            }
            c.isDigit() || (c == '-' && i + 1 < until && text[i + 1].isDigit()) ||
                (c == '.' && i + 1 < until && text[i + 1].isDigit()) -> {
                val e = scanNumber(text, if (c == '-') i + 1 else i, until)
                out.addSpan(i, e, TokKind.NUMBER); i = e
            }
            isIdentStart(c) || c == '.' -> {
                var j = i
                while (j < until && (text[j].isLetterOrDigit() || text[j] in "_.-")) j++
                val word = text.substring(i, j)
                var k = j
                while (k < until && (text[k] == ' ' || text[k] == '\t')) k++
                when {
                    word in setOf("true", "false", "null", "yes", "no", "on", "off", "~") ->
                        out.addSpan(i, j, TokKind.NUMBER)
                    k < until && (text[k] == ':' || (lang == "Config" && text[k] == '=')) &&
                        (lineStart || lang == "JSON") ->
                        out.addSpan(i, j, TokKind.TYPE)
                }
                i = maxOf(j, i + 1)
            }
            else -> i++
        }
    }
}

private fun scanMarkdown(text: String, from: Int, until: Int, out: MutableList<TokSpan>, depth: Int) {
    var i = from
    while (i < until) {
        val le = lineEndOf(text, i, until)
        val line = text.substring(i, le)
        val trimmed = line.trimStart()
        when {
            trimmed.startsWith("```") || trimmed.startsWith("~~~") -> {
                val fence = trimmed.substring(0, 3)
                val info = trimmed.substring(3).trim().substringBefore(' ')
                out.addSpan(i, le, TokKind.TAG)
                var j = if (le < until) le + 1 else until
                var innerEnd = until
                var after = until
                while (j < until) {
                    val ile = lineEndOf(text, j, until)
                    if (text.substring(j, ile).trimStart().startsWith(fence)) {
                        innerEnd = j; after = ile; break
                    }
                    j = if (ile < until) ile + 1 else until
                }
                val innerLang = if (info.isEmpty()) "Text" else editorLanguage(info)
                if (depth < 4 && innerLang != "Text" && innerLang != "Markdown")
                    tokenizeRange(text, innerLang, minOf(le + 1, until), innerEnd, out, depth + 1)
                else out.addSpan(minOf(le + 1, until), innerEnd, TokKind.STRING)
                if (after > innerEnd) out.addSpan(innerEnd, after, TokKind.TAG)
                i = if (after < until) after + 1 else until
            }
            trimmed.startsWith("#") &&
                trimmed.takeWhile { it == '#' }.length in 1..6 &&
                trimmed.getOrNull(trimmed.takeWhile { it == '#' }.length)
                    ?.isWhitespace() == true ->
                { out.addSpan(i, le, TokKind.KEYWORD); i = le + 1 }
            trimmed.startsWith(">") ->
                { out.addSpan(i, le, TokKind.COMMENT); i = le + 1 }
            trimmed == "---" || trimmed == "***" || trimmed == "___" ->
                { out.addSpan(i, le, TokKind.TAG); i = le + 1 }
            else -> {
                // Inline: code, bold, links — scanned left to right, no overlap
                var j = i
                while (j < le) {
                    when {
                        text[j] == '`' -> {
                            val close = text.indexOf('`', j + 1)
                            if (close in (j + 1) until le) {
                                out.addSpan(j, close + 1, TokKind.STRING); j = close + 1
                            } else j++
                        }
                        text.startsWith("**", j) || text.startsWith("__", j) -> {
                            val close = text.indexOf(text.substring(j, j + 2), j + 2)
                            if (close in (j + 2) until le) {
                                out.addSpan(j, close + 2, TokKind.TYPE); j = close + 2
                            } else j += 2
                        }
                        text[j] == '[' -> {
                            val mid = text.indexOf("](", j)
                            val close = if (mid in j until le) text.indexOf(')', mid) else -1
                            if (mid in j until le && close in mid until le) {
                                out.addSpan(j, mid + 1, TokKind.TYPE)
                                out.addSpan(mid + 1, close + 1, TokKind.STRING)
                                j = close + 1
                            } else j++
                        }
                        else -> j++
                    }
                }
                i = le + 1
            }
        }
        if (i > until) i = until
        if (le >= until) break
    }
}


private val SMALI_DIRECTIVES = setOf(
    ".class", ".super", ".implements", ".source", ".field", ".method", ".end",
    ".registers", ".locals", ".param", ".annotation", ".subannotation", ".enum",
    ".line", ".local", ".end-local", ".restart", ".prologue", ".epilogue",
    ".catch", ".catchall", ".packed-switch", ".sparse-switch", ".array-data"
)
private val SMALI_FLAGS = setOf(
    "public", "private", "protected", "static", "final", "abstract", "synthetic",
    "bridge", "varargs", "native", "strictfp", "transient", "volatile",
    "interface", "annotation", "enum", "constructor", "declared-synchronized",
    "synchronized"
)
private val SMALI_OPCODE_PREFIXES = listOf(
    "invoke-", "move", "const", "return", "if-", "goto", "aget", "aput",
    "iget", "iput", "sget", "sput", "new-", "check-cast", "instance-of",
    "array-length", "throw", "monitor-", "cmp-long", "cmpl", "cmpg", "add-", "sub-", "mul-",
    "div-", "rem-", "and-", "or-", "xor-", "shl-", "shr-", "ushr-", "neg-",
    "not-", "filled-new-array", "fill-array-data", "packed-switch",
    "sparse-switch", "nop"
)

/**
 * Smali highlighting: directives (.class/.method/.end ...), access flags,
 * opcodes (invoke-*, move*, const*, if-* ...), registers (v0, p1), labels
 * (:cond_0), type descriptors (Ljava/lang/String;), strings, numbers and
 * # comments. Single pass, same span model as the other languages.
 */
private fun scanSmali(text: String, from: Int, until: Int, out: MutableList<TokSpan>) {
    var i = from
    while (i < until) {
        val c = text[i]
        when {
            c == '#' -> {
                val e = lineEndOf(text, i, until)
                out.addSpan(i, e, TokKind.COMMENT); i = e
            }
            c == '"' -> {
                var j = i + 1
                while (j < until && text[j] != '\n') {
                    if (text[j] == '\\') j++
                    else if (text[j] == '"') { j++; break }
                    j++
                }
                out.addSpan(i, j.coerceAtMost(until), TokKind.STRING); i = j
            }
            c == ':' && i + 1 < until && (text[i + 1].isLetter() || text[i + 1] == '_') -> {
                var j = i + 1
                while (j < until && (text[j].isLetterOrDigit() || text[j] == '_' || text[j] == '$')) j++
                out.addSpan(i, j, TokKind.TAG); i = j
            }
            c == '.' && i + 1 < until && text[i + 1].isLetter() -> {
                var j = i + 1
                while (j < until && (text[j].isLetterOrDigit() || text[j] == '-' || text[j] == '_')) j++
                val word = text.substring(i, j)
                out.addSpan(i, j, if (word in SMALI_DIRECTIVES) TokKind.KEYWORD else TokKind.TAG)
                i = j
            }
            c == 'L' && i + 1 < until && (text[i + 1].isLetter() || text[i + 1] == '_') &&
                (i == from || !(text[i - 1].isLetterOrDigit() || text[i - 1] == '_' || text[i - 1] == '$')) -> {
                var j = i + 1
                while (j < until && (text[j].isLetterOrDigit() || text[j] in "/_$")) j++
                if (j < until && text[j] == ';') {
                    out.addSpan(i, j + 1, TokKind.TYPE); i = j + 1
                } else {
                    out.addSpan(i, j, TokKind.TYPE); i = j
                }
            }
            c.isDigit() || (c == '-' && i + 1 < until && text[i + 1].isDigit()) -> {
                var j = if (c == '-') i + 1 else i
                if (j + 1 < until && text[j] == '0' && (text[j + 1] == 'x' || text[j + 1] == 'X')) {
                    j += 2
                    while (j < until && (text[j].isDigit() || text[j].lowercaseChar() in 'a'..'f')) j++
                } else {
                    while (j < until && (text[j].isDigit() || text[j] == '.')) j++
                }
                if (j < until && text[j] in "LlFfDd") j++
                out.addSpan(i, j, TokKind.NUMBER); i = j
            }
            c.isLetter() || c == '_' || c == '$' -> {
                var j = i
                while (j < until && (text[j].isLetterOrDigit() || text[j] == '-' ||
                        text[j] == '_' || text[j] == '$')) j++
                // A trailing '-' belongs to the next token (e.g. "a->b" refs).
                while (j > i && text[j - 1] == '-') j--
                val word = text.substring(i, j)
                val kind = when {
                    word.length >= 2 && (word[0] == 'v' || word[0] == 'p') &&
                        word.drop(1).all { it.isDigit() } -> TokKind.NUMBER
                    word in SMALI_FLAGS -> TokKind.KEYWORD
                    SMALI_OPCODE_PREFIXES.any {
                        word == it || word.startsWith(it + "-") || word.startsWith(it + "/") ||
                            (it.endsWith("-") && word.startsWith(it))
                    } -> TokKind.FUNCTION
                    word in setOf("void", "boolean", "byte", "char", "short", "int",
                        "long", "float", "double") -> TokKind.TYPE
                    else -> null
                }
                if (kind != null) out.addSpan(i, j, kind)
                i = j
            }
            else -> i++
        }
    }
}

private fun tokenizeRange(
    text: String, lang: String, from: Int, until: Int,
    out: MutableList<TokSpan>, depth: Int = 0
) {
    when (lang) {
        "Text" -> Unit
        "HTML", "XML" -> scanMarkup(text, from, until, out, depth)
        "CSS" -> scanCss(text, from, until, out)
        "JSON", "YAML", "Config" -> scanData(text, lang, from, until, out)
        "Markdown" -> scanMarkdown(text, from, until, out, depth)
        "Smali" -> scanSmali(text, from, until, out)
        else -> scanCode(text, lang, from, until, out, depth)
    }
}

private fun tokenizeEditor(text: String, ext: String, fileName: String): List<TokSpan> {
    val out = mutableListOf<TokSpan>()
    tokenizeRange(text, editorLanguage(ext, fileName), 0, text.length, out)
    out.sortBy { it.start }
    return out
}

// ---------------- find helpers (one definition for count/highlight/nav/replace) ----------------

private fun isWholeWordAt(text: String, start: Int, length: Int): Boolean {
    val beforeOk = start == 0 || !(text[start - 1].isLetterOrDigit() || text[start - 1] == '_')
    val end = start + length
    val afterOk = end >= text.length || !(text[end].isLetterOrDigit() || text[end] == '_')
    return beforeOk && afterOk
}

private fun nextMatch(
    text: String, find: String, from: Int, matchCase: Boolean, wholeWord: Boolean
): Int {
    if (find.isEmpty()) return -1
    var i = text.indexOf(find, from.coerceIn(0, text.length), ignoreCase = !matchCase)
    while (i >= 0) {
        if (!wholeWord || isWholeWordAt(text, i, find.length)) return i
        i = text.indexOf(find, i + 1, ignoreCase = !matchCase)
    }
    return -1
}

private fun prevMatch(
    text: String, find: String, beforeExclusive: Int, matchCase: Boolean, wholeWord: Boolean
): Int {
    if (find.isEmpty() || beforeExclusive <= 0) return -1
    var i = text.lastIndexOf(find, beforeExclusive - 1, ignoreCase = !matchCase)
    while (i >= 0) {
        if (!wholeWord || isWholeWordAt(text, i, find.length)) return i
        if (i == 0) return -1
        i = text.lastIndexOf(find, i - 1, ignoreCase = !matchCase)
    }
    return -1
}

private fun countMatches(
    text: String, find: String, matchCase: Boolean, wholeWord: Boolean,
    before: Int = Int.MAX_VALUE
): Int {
    var count = 0
    var i = nextMatch(text, find, 0, matchCase, wholeWord)
    while (i >= 0 && i < before) {
        count++
        i = nextMatch(text, find, i + find.length, matchCase, wholeWord)
    }
    return count
}

/** Pair for the bracket next to the cursor, ignoring brackets inside strings
 *  and comments. Second value -1 = unmatched. Search is distance-capped. */
private fun bracketPairAt(text: String, cursor: Int, spans: List<TokSpan>): Pair<Int, Int>? {
    fun masked(pos: Int): Boolean {
        var lo = 0
        var hi = spans.lastIndex
        var candidate = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (spans[mid].start <= pos) { candidate = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (candidate < 0) return false
        val s = spans[candidate]
        return pos < s.end && (s.kind == TokKind.STRING || s.kind == TokKind.COMMENT)
    }
    val pairs = mapOf('(' to ')', '[' to ']', '{' to '}', ')' to '(', ']' to '[', '}' to '{')
    for (pos in intArrayOf(cursor - 1, cursor)) {
        if (pos !in text.indices) continue
        val ch = text[pos]
        val mate = pairs[ch] ?: continue
        if (masked(pos)) continue
        val opening = ch in "([{"
        var level = 0
        var i = pos
        val limit = if (opening) minOf(text.length - 1, pos + 30_000)
                    else maxOf(0, pos - 30_000)
        while (true) {
            if (!masked(i)) {
                when (text[i]) {
                    ch -> level++
                    mate -> {
                        level--
                        if (level == 0) return if (opening) pos to i else i to pos
                    }
                }
            }
            if (i == limit) break
            i += if (opening) 1 else -1
        }
        return pos to -1
    }
    return null
}

private fun buildEditorText(
    text: String, spans: List<TokSpan>, pal: EditorPalette,
    find: String, matchCase: Boolean, wholeWord: Boolean,
    lite: Boolean = false
): AnnotatedString = buildAnnotatedString {
    append(text)
    // Merge adjacent/overlapping spans of the same kind into one style range:
    // every extra span is an extra text run the paragraph must shape/paint on
    // every frame the field redraws (cursor blink, scroll, IME resize).
    // In lite mode (very large files) only the kinds that carry the visual
    // structure stay, so a 76K-char JSON does not carry thousands of spans.
    val merged = ArrayList<TokSpan>(spans.size)
    for (sp in spans) {
        if (lite && sp.kind != TokKind.STRING && sp.kind != TokKind.COMMENT &&
            sp.kind != TokKind.KEYWORD) continue
        val last = merged.lastOrNull()
        if (last != null && last.kind == sp.kind && sp.start <= last.end + 1) {
            merged[merged.lastIndex] = last.copy(end = maxOf(last.end, sp.end))
        } else merged.add(sp)
    }
    for (s in merged) {
        val (color, italic, bold) = when (s.kind) {
            TokKind.KEYWORD -> Triple(pal.keyword, false, true)
            TokKind.STRING -> Triple(pal.string, false, false)
            TokKind.COMMENT -> Triple(pal.comment, true, false)
            TokKind.NUMBER -> Triple(pal.number, false, false)
            TokKind.TYPE -> Triple(pal.type, false, false)
            TokKind.TAG -> Triple(pal.tag, false, true)
            TokKind.FUNCTION -> Triple(pal.function, false, false)
        }
        addStyle(
            SpanStyle(color = color,
                fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal),
            s.start.coerceIn(0, text.length), s.end.coerceIn(0, text.length))
    }
    // Current-line and bracket overlays are drawn in drawBehind from the
    // layout, NOT baked in here: baking them in rebuilt this whole
    // AnnotatedString (every span in the file) on every cursor move.
    if (find.isNotEmpty()) {
        var shown = 0
        var i = nextMatch(text, find, 0, matchCase, wholeWord)
        while (i >= 0 && shown < 2_000) {
            addStyle(SpanStyle(background = pal.findBg), i, i + find.length)
            shown++
            i = nextMatch(text, find, i + find.length, matchCase, wholeWord)
        }
    }
}

/** Vertical guides at each indent level, drawn ONLY for visual rows in
 *  [visibleTop, visibleBottom] (field coordinates). The old version walked
 *  every logical line of the file on every draw frame, so fling-scrolling a
 *  1,000+ line file re-measured thousands of lines per frame = the stutter. */
private fun DrawScope.drawIndentGuides(
    layout: TextLayoutResult, text: String, lineStarts: IntArray,
    visualStarts: IntArray, color: Color,
    visibleTop: Float, visibleBottom: Float
) {
    if (layout.layoutInput.text.length != text.length || visualStarts.isEmpty()) return
    val stroke = 1.dp.toPx()
    val lineH = layout.getLineBottom(0) - layout.getLineTop(0)
    if (lineH <= 0f) return
    val firstRow = ((visibleTop / lineH).toInt() - 1).coerceIn(0, visualStarts.lastIndex)
    val lastRow = ((visibleBottom / lineH).toInt() + 1).coerceIn(firstRow, visualStarts.lastIndex)
    for (row in firstRow..lastRow) {
        val start = visualStarts[row]
        // Only logical line starts carry indent; wrapped continuations skip.
        val logical = lineStarts.binarySearch(start)
        if (logical < 0) continue
        val end = if (logical + 1 < lineStarts.size) lineStarts[logical + 1] - 1 else text.length
        if (start >= end) continue
        var q = start
        var columns = 0
        var tabIndent = false
        while (q < end && (text[q] == ' ' || text[q] == '\t')) {
            if (text[q] == '\t') { columns += 4; tabIndent = true } else columns++
            q++
        }
        val levels = columns / 4
        if (levels == 0 || q >= end) continue
        val top = layout.getLineTop(row)
        val bottom = layout.getLineBottom(row)
        for (level in 1..levels) {
            val colOffset = if (tabIndent) start + level else start + level * 4
            if (colOffset > q) break
            val x = layout.getHorizontalPosition(minOf(colOffset, end), true)
            drawLine(color, Offset(x, top), Offset(x, bottom), strokeWidth = stroke)
        }
    }
}

/** Result of loading a document into the editor: text, or why it cannot be shown. */
private sealed interface EditorLoad {
    data class Ok(val text: String) : EditorLoad
    data object TooBig : EditorLoad
    data class Failed(val message: String) : EditorLoad
}

private const val EDITOR_MAX_BYTES = 2_000_000
private const val EDITOR_MAX_TABS = 8

/** Extensions offered by the in-editor "Open file" picker (text/code only). */
private val EDITOR_TEXT_EXTS = setOf(
    "txt", "md", "markdown", "kt", "kts", "java", "js", "mjs", "cjs", "ts", "tsx", "jsx",
    "py", "html", "htm", "css", "scss", "xml", "svg", "json", "jsonc", "sh", "bash", "zsh",
    "yml", "yaml", "ini", "cfg", "conf", "properties", "toml", "env", "c", "h", "cpp", "cc",
    "hpp", "rs", "go", "php", "rb", "sql", "gradle", "lua", "dart", "swift", "scala",
    "groovy", "pl", "pm", "r", "csv", "log", "smali", "pro", "gitignore", "dockerignore"
)

/** Recently edited files (this process only), newest first. */
private val recentEditorFiles = mutableStateListOf<String>()

private fun noteRecentEditorFile(path: String) {
    recentEditorFiles.remove(path)
    recentEditorFiles.add(0, path)
    while (recentEditorFiles.size > 12) recentEditorFiles.removeAt(recentEditorFiles.lastIndex)
}


// ---------------- XML / JSON tools (editor) ----------------

private data class XmlNode(
    val tag: String, val depth: Int, val line: Int, val offset: Int, val label: String
)

private data class XmlCheck(val error: String?, val errorLine: Int, val nodes: List<XmlNode>)

/**
 * Lightweight XML structure check + outline. Verifies tag nesting (the error
 * names the line), and lists every element with its depth for the tree view.
 * It is not a full XML parser: entities, DTDs and attribute syntax are not
 * validated. Tag text itself is never rewritten by the checker.
 */
private fun checkXml(text: String): XmlCheck {
    val nodes = ArrayList<XmlNode>()
    val stack = ArrayList<Pair<String, Int>>()
    var i = 0
    var line = 1
    fun advance(to: Int) {
        while (i < to && i < text.length) { if (text[i] == '\n') line++; i++ }
    }
    while (i < text.length) {
        val lt = text.indexOf('<', i)
        if (lt < 0) break
        advance(lt)
        val tagLine = line
        when {
            text.startsWith("<!--", i) -> {
                val end = text.indexOf("-->", i + 4)
                if (end < 0) return XmlCheck("Unclosed comment", tagLine, nodes)
                advance(end + 3)
            }
            text.startsWith("<![CDATA[", i) -> {
                val end = text.indexOf("]]>", i + 9)
                if (end < 0) return XmlCheck("Unclosed CDATA section", tagLine, nodes)
                advance(end + 3)
            }
            text.startsWith("<?", i) -> {
                val end = text.indexOf("?>", i + 2)
                if (end < 0) return XmlCheck("Unclosed processing instruction", tagLine, nodes)
                advance(end + 2)
            }
            text.startsWith("<!", i) -> {
                val end = text.indexOf('>', i + 2)
                if (end < 0) return XmlCheck("Unclosed declaration", tagLine, nodes)
                advance(end + 1)
            }
            text.startsWith("</", i) -> {
                val end = text.indexOf('>', i + 2)
                if (end < 0) return XmlCheck("Unclosed closing tag", tagLine, nodes)
                val name = text.substring(i + 2, end).trim()
                if (stack.isEmpty() || stack.last().first != name) {
                    val open = stack.lastOrNull()
                    return XmlCheck(
                        if (open == null) "Closing </$name> has no opening tag"
                        else "Closing </$name> does not match <${open.first}> opened on line ${open.second}",
                        tagLine, nodes
                    )
                }
                stack.removeAt(stack.lastIndex)
                advance(end + 1)
            }
            else -> {
                // Opening or self-closing tag: find '>' outside quotes.
                var j = i + 1
                var quote = ' '
                while (j < text.length) {
                    val ch = text[j]
                    if (quote != ' ') { if (ch == quote) quote = ' ' }
                    else if (ch == '"' || ch == '\'') quote = ch
                    else if (ch == '>') break
                    j++
                }
                if (j >= text.length) return XmlCheck("Unclosed tag", tagLine, nodes)
                val inside = text.substring(i + 1, j)
                val selfClosing = inside.trimEnd().endsWith("/")
                val name = inside.trim().takeWhile { !it.isWhitespace() && it != '/' }
                if (name.isEmpty()) return XmlCheck("Empty tag name", tagLine, nodes)
                val label = Regex("(?:android:name|name)\\s*=\\s*\"([^\"]*)\"")
                    .find(inside)?.groupValues?.get(1).orEmpty()
                if (nodes.size < 5000) nodes += XmlNode(name, stack.size, tagLine, i, label)
                if (!selfClosing) stack += name to tagLine
                advance(j + 1)
            }
        }
    }
    if (stack.isNotEmpty()) {
        val open = stack.last()
        return XmlCheck("<${open.first}> opened on line ${open.second} is never closed", open.second, nodes)
    }
    if (nodes.isEmpty()) return XmlCheck("No XML elements found", 1, nodes)
    return XmlCheck(null, -1, nodes)
}

/**
 * Re-indents XML by element depth. Original tag text (attributes included)
 * is kept verbatim; only whitespace between tags changes. Returns null when
 * the structure check fails, so a broken file is never "formatted" blindly.
 */
private fun formatXml(text: String): String? {
    if (checkXml(text).error != null) return null
    val out = StringBuilder(text.length + 256)
    var depth = 0
    var i = 0
    fun emit(indent: Int, chunk: String) {
        if (chunk.isBlank()) return
        if (out.isNotEmpty()) out.append('\n')
        repeat(indent.coerceAtLeast(0)) { out.append("    ") }
        out.append(chunk.trim())
    }
    while (i < text.length) {
        val lt = text.indexOf('<', i)
        if (lt < 0) { emit(depth, text.substring(i)); break }
        if (lt > i) emit(depth, text.substring(i, lt))
        val end = when {
            text.startsWith("<!--", lt) -> text.indexOf("-->", lt + 4).let { if (it < 0) text.length else it + 3 }
            text.startsWith("<![CDATA[", lt) -> text.indexOf("]]>", lt + 9).let { if (it < 0) text.length else it + 3 }
            text.startsWith("<?", lt) -> text.indexOf("?>", lt + 2).let { if (it < 0) text.length else it + 2 }
            else -> {
                var j = lt + 1
                var quote = ' '
                while (j < text.length) {
                    val ch = text[j]
                    if (quote != ' ') { if (ch == quote) quote = ' ' }
                    else if (ch == '"' || ch == '\'') quote = ch
                    else if (ch == '>') break
                    j++
                }
                minOf(j + 1, text.length)
            }
        }
        val tag = text.substring(lt, end)
        when {
            tag.startsWith("</") -> { depth--; emit(depth, tag) }
            tag.startsWith("<?") || tag.startsWith("<!") -> emit(depth, tag)
            tag.trimEnd().endsWith("/>") -> emit(depth, tag)
            else -> { emit(depth, tag); depth++ }
        }
        i = end
    }
    return out.toString() + "\n"
}

/** Pretty-prints JSON with 2-space indent; null + message via [jsonError]. */
private fun formatJson(text: String): String? = runCatching {
    val t = text.trim()
    when {
        t.startsWith("{") -> org.json.JSONObject(t).toString(2)
        t.startsWith("[") -> org.json.JSONArray(t).toString(2)
        else -> null
    }
}.getOrNull()

/** Validation message for JSON, with line number when the parser reports a position. */
private fun jsonError(text: String): String? {
    val t = text.trim()
    if (t.isEmpty()) return "Empty file"
    return try {
        when {
            t.startsWith("{") -> org.json.JSONObject(t)
            t.startsWith("[") -> org.json.JSONArray(t)
            else -> return "JSON must start with { or ["
        }
        null
    } catch (e: Exception) {
        val msg = e.message ?: "Invalid JSON"
        val at = Regex("""at character (\d+)""").find(msg)?.groupValues?.get(1)?.toIntOrNull()
        if (at != null) {
            val line = text.take(at.coerceIn(0, text.length)).count { it == '\n' } + 1
            "$msg (line $line)"
        } else msg
    }
}

/** Basic AndroidManifest sanity hints. Advice only; nothing is auto-changed. */
private fun manifestHints(text: String): List<String> {
    val hints = ArrayList<String>()
    val check = checkXml(text)
    if (check.error != null) hints += "XML structure: ${check.error} (line ${check.errorLine})"
    if (!text.contains("<manifest")) hints += "No <manifest> root element found."
    if (!text.contains("xmlns:android")) {
        hints += "Missing xmlns:android declaration; android: attributes will not resolve."
    }
    if (!text.contains("<application")) hints += "No <application> element found."
    if (text.contains("<application") && !text.contains("android:label")) {
        hints += "No android:label found; the app name may fall back to the package name."
    }
    val perms = Regex("<uses-permission[^>]*android:name\\s*=\\s*\"([^\"]*)\"")
        .findAll(text).map { it.groupValues[1] }.toList()
    hints += "${perms.size} uses-permission entr${if (perms.size == 1) "y" else "ies"}" +
        if (perms.isNotEmpty()) ": " + perms.joinToString(", ") { it.substringAfterLast('.') } else "."
    // Components with an intent-filter need android:exported on Android 12+.
    val compRe = Regex("""<(activity|service|receiver)\b[^>]*>""")
    var missingExported = 0
    for (m in compRe.findAll(text)) {
        val after = text.substring(m.range.last + 1).take(2000)
        val closeIdx = after.indexOf("</" + m.groupValues[1] + ">")
        val body = if (closeIdx >= 0) after.substring(0, closeIdx) else after
        if (body.contains("<intent-filter") && !m.value.contains("android:exported")) {
            missingExported++
        }
    }
    if (missingExported > 0) {
        hints += "$missingExported component(s) have an <intent-filter> but no android:exported " +
            "(required when targeting Android 12 or newer)."
    }
    if (text.contains("android:debuggable=\"true\"")) {
        hints += "android:debuggable=\"true\" is set; remove it for a release build."
    }
    if (text.contains("android:allowBackup=\"true\"")) {
        hints += "android:allowBackup=\"true\": app data can be backed up via adb."
    }
    return hints
}

/**
 * Per-tab editor state. Held by the tab host (keyed by path) so switching
 * tabs preserves text, dirty flag, undo/redo, scroll, find and fold state
 * without keeping every tab's editor composed (RAM on 4 GB phones).
 */
private class EditorSession {
    val valueState = mutableStateOf(TextFieldValue(""))
    val savedTextState = mutableStateOf("")
    val loadedState = mutableStateOf(false)
    val tooBigState = mutableStateOf(false)
    val loadErrorState = mutableStateOf<String?>(null)
    val findState = mutableStateOf("")
    val replState = mutableStateOf("")
    val showFindState = mutableStateOf(false)
    val matchCaseState = mutableStateOf(false)
    val wholeWordState = mutableStateOf(false)
    val wrapState = mutableStateOf(true)
    val highlightState = mutableStateOf(true)
    val indentGuidesState = mutableStateOf(true)
    val fontSizeState = mutableIntStateOf(13)
    val lastPushState = mutableLongStateOf(0L)
    val foldModeState = mutableStateOf(false)
    val encodingState = mutableStateOf("UTF-8")
    val backupState = mutableStateOf(true)
    val undoStack = mutableStateListOf<TextFieldValue>()
    val redoStack = mutableStateListOf<TextFieldValue>()
    val foldedStarts = mutableStateListOf<Int>() // 0-based start lines
    val scroll = ScrollState(0)
    val dirty: Boolean
        get() = loadedState.value && valueState.value.text != savedTextState.value
}

/**
 * Brace-block fold ranges: start line (0-based) -> end line (0-based, the
 * closing-brace line), only where at least one line would be hidden.
 * Braces inside strings/comments are skipped via the tokenizer's literal
 * skipper, so a "}" in a string never closes a block. View-only: folding
 * never modifies the text.
 */
private fun computeFoldRanges(text: String, lang: String): Map<Int, Int> {
    val ranges = HashMap<Int, Int>()
    val stack = ArrayDeque<Pair<Int, Int>>() // brace index to line
    var line = 0
    var i = 0
    val n = text.length
    while (i < n) {
        val c = text[i]
        if (c == '\n') { line++; i++; continue }
        if (c == '/' || c == '#' || c == '"' || c == '\'' || c == '`' || c == '-' || c == '[') {
            val skip = skipLiteral(text, i, n, lang, 0)
            if (skip > i) {
                // Count newlines inside the skipped literal/comment.
                var j = i
                while (j < skip) { if (text[j] == '\n') line++; j++ }
                i = skip
                continue
            }
        }
        when (c) {
            '{' -> stack.addLast(i to line)
            '}' -> if (stack.isNotEmpty()) {
                val (_, startLine) = stack.removeLast()
                if (line > startLine + 1) {
                    // Keep the widest range if a line opens several blocks.
                    val prev = ranges[startLine]
                    if (prev == null || line > prev) ranges[startLine] = line
                }
            }
        }
        i++
    }
    return ranges
}

/** Writes [text] to [file] in [encodingName]; keeps a .bak copy first when asked. */
private fun writeEditorFile(file: File, text: String, encodingName: String, backup: Boolean) {
    if (backup && file.isFile) {
        var bak = File(file.parentFile, file.name + ".bak")
        if (bak.exists()) {
            bak = File(file.parentFile, file.name + "." + System.currentTimeMillis() + ".bak")
        }
        file.copyTo(bak, overwrite = false)
    }
    val charset = runCatching { java.nio.charset.Charset.forName(encodingName) }
        .getOrDefault(Charsets.UTF_8)
    file.writeBytes(text.toByteArray(charset))
}

/**
 * In-app editor (file path from VaultX's own browser), tabbed: up to
 * [EDITOR_MAX_TABS] files, each with its own [EditorSession] (text, dirty,
 * undo/redo, scroll, folds). Only the active tab is composed; inactive
 * sessions stay in memory. Closing a dirty tab, or leaving with dirty
 * tabs, asks Save / Discard / Cancel first.
 */
@Composable
fun EditorScreen(path: String, nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tabs = remember(path) { mutableStateListOf(path) }
    val sessions = remember(path) { HashMap<String, EditorSession>() }
    var activePath by remember(path) { mutableStateOf(path) }
    var showPicker by remember { mutableStateOf(false) }
    var showRecent by remember { mutableStateOf(false) }
    var closeRequest by remember { mutableStateOf<String?>(null) }
    var confirmExitAll by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }

    fun sessionFor(p: String) = sessions.getOrPut(p) { EditorSession() }
    fun openTab(p: String) {
        noteRecentEditorFile(p)
        if (p in tabs) { activePath = p; return }
        if (tabs.size >= EDITOR_MAX_TABS) {
            Toast.makeText(ctx, "Tab limit ($EDITOR_MAX_TABS) reached — close a tab first",
                Toast.LENGTH_LONG).show()
            return
        }
        tabs.add(p)
        activePath = p
    }
    fun removeTab(p: String) {
        val idx = tabs.indexOf(p)
        tabs.remove(p)
        sessions.remove(p)
        if (tabs.isEmpty()) { nav.popBackStack(); return }
        if (activePath == p) activePath = tabs[idx.coerceAtMost(tabs.lastIndex)]
    }
    fun requestClose(p: String) {
        if (sessions[p]?.dirty == true) closeRequest = p else removeTab(p)
    }
    fun saveTab(p: String, then: () -> Unit) {
        val session = sessions[p] ?: run { then(); return }
        val snapshot = session.valueState.value.text
        busy = true
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    writeEditorFile(File(p), snapshot,
                        session.encodingState.value, session.backupState.value)
                }
            }
                .onSuccess {
                    session.savedTextState.value = snapshot
                    Toast.makeText(ctx, "Saved ${File(p).name}", Toast.LENGTH_SHORT).show()
                    then()
                }
                .onFailure {
                    Toast.makeText(ctx, it.message ?: "Save failed", Toast.LENGTH_LONG).show()
                }
            busy = false
        }
    }
    // derivedStateOf: host recomposes only when the dirty flag flips,
    // not on every keystroke in the active tab.
    val anyDirty by remember { derivedStateOf { tabs.any { sessions[it]?.dirty == true } } }
    fun requestExit() { if (anyDirty) confirmExitAll = true else nav.popBackStack() }
    androidx.activity.compose.BackHandler(anyDirty) { confirmExitAll = true }
    LaunchedEffect(activePath) { noteRecentEditorFile(activePath) }

    if (showPicker) InAppFilePicker(
        title = "Open in new tab",
        multi = false,
        onDismiss = { showPicker = false },
        extensions = EDITOR_TEXT_EXTS,
        onPicked = { files ->
            showPicker = false
            files.firstOrNull()?.let { openTab(it.absolutePath) }
        }
    )
    if (showRecent) {
        // Recent files + text siblings of the active file (listed off-thread).
        var siblings by remember(activePath) { mutableStateOf<List<File>>(emptyList()) }
        LaunchedEffect(activePath) {
            siblings = withContext(Dispatchers.IO) {
                File(activePath).parentFile?.listFiles()
                    ?.filter { it.isFile && it.extension.lowercase() in EDITOR_TEXT_EXTS }
                    ?.sortedBy { it.name.lowercase() }?.take(200) ?: emptyList()
            }
        }
        val recent = recentEditorFiles.filter { it !in tabs }
        AlertDialog(
            onDismissRequest = { showRecent = false },
            title = { Text("Open file") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    if (recent.isNotEmpty()) {
                        item { Text("Recent", style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(vertical = 6.dp)) }
                        items(recent, key = { "r:$it" }) { p ->
                            ListItem(
                                modifier = Modifier.clickable {
                                    showRecent = false; openTab(p)
                                },
                                headlineContent = { Text(File(p).name, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text(p, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis) })
                        }
                    }
                    item { Text("Same folder", style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(vertical = 6.dp)) }
                    items(siblings, key = { "s:${it.absolutePath}" }) { f ->
                        ListItem(
                            modifier = Modifier.clickable {
                                showRecent = false; openTab(f.absolutePath)
                            },
                            headlineContent = { Text(f.name, maxLines = 1,
                                overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Text(if (f.absolutePath in tabs) "Already open" else f.parent ?: "",
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            })
                    }
                }
            },
            confirmButton = {
                TextButton({ showRecent = false; showPicker = true }) { Text("Browse…") }
            },
            dismissButton = { TextButton({ showRecent = false }) { Text("Cancel") } }
        )
    }
    closeRequest?.let { p ->
        AlertDialog(
            onDismissRequest = { closeRequest = null },
            title = { Text("Save changes?") },
            text = { Text("${File(p).name} has changes that are not saved.") },
            confirmButton = {
                TextButton({ closeRequest = null; saveTab(p) { removeTab(p) } },
                    enabled = !busy) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton({ closeRequest = null }) { Text("Cancel") }
                    TextButton({ closeRequest = null; removeTab(p) }) { Text("Discard") }
                }
            }
        )
    }
    if (confirmExitAll) {
        val dirtyNames = tabs.filter { sessions[it]?.dirty == true }
            .joinToString(", ") { File(it).name }
        AlertDialog(
            onDismissRequest = { confirmExitAll = false },
            title = { Text("Save changes?") },
            text = { Text("Unsaved changes in: $dirtyNames") },
            confirmButton = {
                TextButton({
                    confirmExitAll = false
                    val dirtyTabs = tabs.filter { sessions[it]?.dirty == true }
                    busy = true
                    scope.launch {
                        var failed = false
                        for (p in dirtyTabs) {
                            val session = sessions[p] ?: continue
                            val snapshot = session.valueState.value.text
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    writeEditorFile(File(p), snapshot,
                                        session.encodingState.value, session.backupState.value)
                                }
                            }.onSuccess { session.savedTextState.value = snapshot }
                                .onFailure { failed = true }
                        }
                        busy = false
                        if (failed) Toast.makeText(ctx,
                            "Some files could not be saved", Toast.LENGTH_LONG).show()
                        else nav.popBackStack()
                    }
                }, enabled = !busy) { Text("Save all") }
            },
            dismissButton = {
                Row {
                    TextButton({ confirmExitAll = false }) { Text("Cancel") }
                    TextButton({ confirmExitAll = false; nav.popBackStack() }) {
                        Text("Discard")
                    }
                }
            }
        )
    }

    Column(Modifier.fillMaxSize()) {
        // Tab strip
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LazyRow(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(tabs, key = { it }) { p ->
                        val active = p == activePath
                        val dirtyTab by remember(p) {
                            derivedStateOf { sessions[p]?.dirty == true }
                        }
                        Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (active)
                                MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable { activePath = p }
                        ) {
                            Row(
                                Modifier.padding(start = 10.dp, end = 2.dp,
                                    top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(File(p).name + if (dirtyTab) " •" else "",
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.widthIn(max = 140.dp))
                                IconButton({ requestClose(p) },
                                    Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.Close, "Close tab",
                                        Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
                IconButton({ showRecent = true }) {
                    Icon(Icons.Rounded.History, "Recent / same folder")
                }
                IconButton({ showPicker = true }) {
                    Icon(Icons.Rounded.Add, "Open file in new tab")
                }
            }
        }
        val file = File(activePath)
        // weight(1f): the editor is fillMaxSize, so without this it would
        // claim the full height and push its status strip off-screen.
        Box(Modifier.weight(1f)) {
        key(activePath, reloadTick) {
            EditorScreenInternal(
                displayName = file.name,
                ext = file.extension,
                session = sessionFor(activePath),
                handleBack = false,
                onOpenFile = { showPicker = true },
                load = {
                    withContext(Dispatchers.IO) {
                        when {
                            file.length() > EDITOR_MAX_BYTES -> EditorLoad.TooBig
                            else -> runCatching {
                                val charset = runCatching {
                                    java.nio.charset.Charset.forName(
                                        sessionFor(activePath).encodingState.value)
                                }.getOrDefault(Charsets.UTF_8)
                                EditorLoad.Ok(
                                    String(file.readBytes(), charset).removePrefix("\uFEFF"))
                            }.getOrElse {
                                EditorLoad.Failed(it.message ?: "Cannot read this file")
                            }
                        }
                    }
                },
                save = { text ->
                    withContext(Dispatchers.IO) {
                        val ses = sessionFor(activePath)
                        writeEditorFile(file, text, ses.encodingState.value, ses.backupState.value)
                        "Saved" + if (ses.backupState.value) " (backup .bak kept)" else ""
                    }
                },
                fileBacked = true,
                onReloadEncoding = { enc ->
                    val ses = sessionFor(activePath)
                    ses.encodingState.value = enc
                    ses.loadedState.value = false
                    ses.tooBigState.value = false
                    ses.loadErrorState.value = null
                    reloadTick++
                },
                onExit = { requestExit() }
            )
        }
        }
    }
}

/**
 * Editor opened from another app ("Open with" chooser). Reads only the URI the
 * user picked via ContentResolver and saves back to that same URI when the
 * sender granted write access; otherwise a copy is saved to
 * Download/VaultX_Edited (or the app folder) and the message says so plainly.
 */
@Composable
fun EditorUriScreen(uri: Uri, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val displayName = remember(uri) { editorDisplayName(ctx, uri) }
    val ext = remember(displayName, uri) {
        displayName.substringAfterLast('.', "")
            .ifEmpty { editorExtForMime(ctx.contentResolver.getType(uri)) }
    }
    EditorScreenInternal(
        displayName = displayName,
        ext = ext,
        load = {
            withContext(Dispatchers.IO) {
                runCatching {
                    if (uri.scheme == "file") {
                        val f = File(uri.path ?: throw IllegalStateException("Bad file path"))
                        if (f.length() > EDITOR_MAX_BYTES) EditorLoad.TooBig
                        else EditorLoad.Ok(f.readText())
                    } else {
                        val size = editorUriSize(ctx, uri)
                        if (size != null && size > EDITOR_MAX_BYTES) EditorLoad.TooBig
                        else {
                            val bytes = ctx.contentResolver.openInputStream(uri)?.use { input ->
                                val buf = ByteArray(EDITOR_MAX_BYTES + 1)
                                var total = 0
                                while (total < buf.size) {
                                    val n = input.read(buf, total, buf.size - total)
                                    if (n < 0) break
                                    total += n
                                }
                                buf.copyOf(total)
                            } ?: throw IllegalStateException("Cannot open this file")
                            if (bytes.size > EDITOR_MAX_BYTES) EditorLoad.TooBig
                            else EditorLoad.Ok(
                                bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
                            )
                        }
                    }
                }.getOrElse { EditorLoad.Failed(it.message ?: "Cannot read this file") }
            }
        },
        save = { text ->
            withContext(Dispatchers.IO) {
                val direct = runCatching {
                    if (uri.scheme == "file") {
                        File(uri.path ?: throw IllegalStateException("Bad file path"))
                            .writeText(text)
                    } else {
                        val out = ctx.contentResolver.openOutputStream(uri, "wt")
                            ?: throw IllegalStateException("Not writable")
                        out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    }
                    "Saved"
                }
                direct.getOrElse {
                    // No write grant for the original (common for VIEW intents):
                    // keep the edit as a copy and tell the user exactly where.
                    val copy = editorFallbackCopy(ctx, displayName, text)
                    "Original is read-only — copy saved to ${copy.absolutePath}"
                }
            }
        },
        onExit = onExit
    )
}

private fun editorDisplayName(ctx: Context, uri: Uri): String {
    if (uri.scheme == "file") return File(uri.path ?: "").name.ifEmpty { "Untitled" }
    val fromProvider = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()
    return fromProvider?.takeIf { it.isNotBlank() }
        ?: Uri.decode(uri.lastPathSegment ?: "").substringAfterLast('/').ifBlank { "Untitled" }
}

private fun editorUriSize(ctx: Context, uri: Uri): Long? = runCatching {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
        ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
}.getOrNull()

private fun editorExtForMime(mime: String?): String = when (mime?.lowercase()) {
    "application/json" -> "json"
    "application/xml", "text/xml" -> "xml"
    "text/html" -> "html"
    "text/css" -> "css"
    "text/javascript", "application/javascript", "application/x-javascript" -> "js"
    "text/markdown" -> "md"
    "text/csv" -> "csv"
    "application/x-yaml", "application/yaml", "text/yaml" -> "yaml"
    "application/toml", "application/x-toml" -> "toml"
    "application/sql", "application/x-sql" -> "sql"
    else -> "txt"
}

private fun editorFallbackCopy(ctx: Context, displayName: String, text: String): File {
    val safeName = displayName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "untitled.txt" }
    val dirs = listOfNotNull(
        runCatching {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VaultX_Edited")
        }.getOrNull(),
        ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, "VaultX_Edited") },
        File(ctx.filesDir, "VaultX_Edited")
    )
    var lastError: Exception? = null
    for (dir in dirs) {
        try {
            dir.mkdirs()
            var target = File(dir, safeName)
            var n = 1
            while (target.exists()) {
                val base = safeName.substringBeforeLast('.', safeName)
                val extPart = safeName.substringAfterLast('.', "")
                target = File(dir, if (extPart.isEmpty()) "$base ($n)" else "$base ($n).$extPart")
                n++
            }
            target.writeText(text)
            return target
        } catch (e: Exception) {
            lastError = e
        }
    }
    throw lastError ?: IllegalStateException("Cannot save a copy")
}

@Composable
private fun EditorScreenInternal(
    displayName: String,
    ext: String,
    load: suspend () -> EditorLoad,
    save: suspend (String) -> String,
    onExit: () -> Unit,
    session: EditorSession? = null,
    handleBack: Boolean = true,
    onOpenFile: (() -> Unit)? = null,
    fileBacked: Boolean = false,
    onReloadEncoding: ((String) -> Unit)? = null
) {
    val ctx = LocalContext.current
    // Tabbed mode passes a host-held session so state survives tab switches;
    // single-file (URI) mode keeps its own, exactly as before.
    val ses = session ?: remember { EditorSession() }
    var value by ses.valueState
    var savedText by ses.savedTextState
    var loaded by ses.loadedState
    var tooBig by ses.tooBigState
    var loadError by ses.loadErrorState
    var saving by remember { mutableStateOf(false) }
    var find by ses.findState
    var repl by ses.replState
    var showFind by ses.showFindState
    var matchCase by ses.matchCaseState
    var wholeWord by ses.wholeWordState
    var wrap by ses.wrapState
    var highlight by ses.highlightState
    var indentGuides by ses.indentGuidesState
    var fontSize by ses.fontSizeState
    var foldMode by ses.foldModeState
    var encoding by ses.encodingState
    var backupOnSave by ses.backupState
    var toolMessage by remember { mutableStateOf<String?>(null) }
    var showXmlTree by remember { mutableStateOf(false) }
    var showManifest by remember { mutableStateOf(false) }
    var pendingEncoding by remember { mutableStateOf<String?>(null) }
    val foldedStarts = ses.foldedStarts
    var menu by remember { mutableStateOf(false) }
    var gotoLine by remember { mutableStateOf<String?>(null) }
    val undoStack = ses.undoStack
    val redoStack = ses.redoStack
    var lastPush by ses.lastPushState
    val scroll = ses.scroll
    val scope = rememberCoroutineScope()
    val dirty = loaded && value.text != savedText
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    // Palette from colorScheme tokens only, so every style (Main/Purple/Cyan/
    // Dual) x light/dark/AMOLED stays on-palette. Blends give distinct hues
    // where a scheme has few chromatic tokens (Main: secondary is grey, so
    // number=secondary used to be identical to type=onSurfaceVariant, and
    // comment=outline was ~3:1 on light). Find/bracket use container tokens:
    // secondaryContainer is near-background in Main and was invisible.
    val pal = remember(scheme) {
        EditorPalette(
            keyword = scheme.primary,
            string = lerp(scheme.tertiary, scheme.onSurface, 0.10f),
            comment = lerp(scheme.onSurfaceVariant, scheme.outline, 0.45f),
            number = lerp(lerp(scheme.error, scheme.tertiary, 0.30f), scheme.onSurface, 0.18f),
            type = scheme.onSurfaceVariant,
            tag = lerp(scheme.primary, scheme.tertiary, 0.55f),
            function = lerp(scheme.secondary, scheme.primary, 0.45f),
            currentLine = scheme.primary.copy(alpha = 0.10f),
            findBg = scheme.primaryContainer,
            bracketBg = scheme.tertiaryContainer,
            unmatchedBg = scheme.errorContainer,
            guide = scheme.outline.copy(alpha = 0.35f)
        )
    }
    // Latest layout for jump-to / indent guides; visual line starts drive the
    // gutter so wrapped continuation rows get a blank instead of drifting.
    val layoutHolder = remember { arrayOfNulls<TextLayoutResult>(1) }
    // Read ONLY in draw phase (gutter canvas / indent guides): writing it
    // must never recompose the whole editor.
    val visualStartsState = remember { mutableStateOf(IntArray(0)) }

    LaunchedEffect(displayName) {
        if (loaded) return@LaunchedEffect // tab switch: keep session state
        when (val r = load()) {
            is EditorLoad.Ok -> { value = TextFieldValue(r.text); savedText = r.text }
            EditorLoad.TooBig -> tooBig = true
            is EditorLoad.Failed -> loadError = r.message
        }
        loaded = true
    }
    fun save(onDone: (() -> Unit)? = null) {
        if (saving) return
        saving = true
        val snapshot = value.text
        scope.launch {
            runCatching { save(snapshot) }
                .onSuccess { message ->
                    savedText = snapshot
                    Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
                    onDone?.invoke()
                }
                .onFailure { Toast.makeText(ctx, it.message ?: "Save failed", Toast.LENGTH_LONG).show() }
            saving = false
        }
    }
    fun pushUndo(prev: TextFieldValue, force: Boolean) {
        val now = System.currentTimeMillis()
        if (force || now - lastPush > 700 || undoStack.isEmpty()) {
            undoStack.add(prev)
            while (undoStack.size > 100) undoStack.removeAt(0)
            while (undoStack.size > 1 && undoStack.sumOf { it.text.length } > 3_000_000)
                undoStack.removeAt(0)
            lastPush = now
        }
        redoStack.clear()
    }
    fun applyEdit(newValue: TextFieldValue, forceUndo: Boolean = false) {
        if (newValue.text != value.text) {
            // Folded line numbers would drift after an edit; drop folds
            // rather than fold the wrong block. Text itself is untouched.
            if (foldedStarts.isNotEmpty()) foldedStarts.clear()
            // Paste / replace / delete-selection / newline are their own undo
            // step; only single-char typing coalesces within 700 ms.
            val big = forceUndo ||
                kotlin.math.abs(newValue.text.length - value.text.length) != 1 ||
                value.selection.length > 1 ||
                (newValue.text.length == value.text.length + 1 &&
                    newValue.selection.start > 0 &&
                    newValue.text.getOrNull(newValue.selection.start - 1) == '\n')
            pushUndo(value, big)
        }
        value = newValue
    }
    fun undo() {
        if (undoStack.isNotEmpty()) {
            redoStack.add(value)
            while (redoStack.size > 100) redoStack.removeAt(0)
            value = undoStack.removeAt(undoStack.lastIndex)
            foldedStarts.clear()
            lastPush = 0L // next edit must not coalesce into the undone chunk
        }
    }
    fun redo() {
        if (redoStack.isNotEmpty()) {
            undoStack.add(value)
            value = redoStack.removeAt(redoStack.lastIndex)
            foldedStarts.clear()
            lastPush = 0L
        }
    }

    val text = value.text
    val cursor = value.selection.start.coerceIn(0, text.length)
    // Line index built once per text change; cursor moves binary-search it
    // instead of recounting newlines over the whole document each frame.
    val lineStarts = remember(text) {
        val starts = mutableListOf(0)
        var idx = text.indexOf('\n')
        while (idx >= 0) { starts.add(idx + 1); idx = text.indexOf('\n', idx + 1) }
        starts.toIntArray()
    }
    val totalLines = lineStarts.size
    val curLineIdx = lineStarts.binarySearch(cursor).let {
        (if (it >= 0) it else -it - 2).coerceIn(0, totalLines - 1)
    }
    val curLine = curLineIdx + 1
    val lineStart = lineStarts[curLineIdx]
    val lineEnd = if (curLineIdx + 1 < totalLines) lineStarts[curLineIdx + 1] - 1 else text.length
    val curCol = cursor - lineStart + 1
    val canHighlight = highlight && text.length <= 200_000
    val liteHighlight = text.length > 40_000
    // Tokenize OFF the main thread, debounced for large files. The old code
    // tokenized synchronously in composition on every keystroke, which froze
    // typing/scrolling on big .json/.txt files. Previous spans stay applied
    // (clamped to the new text) until fresh ones land, so nothing flickers.
    var spans by remember { mutableStateOf<List<TokSpan>>(emptyList()) }
    LaunchedEffect(text, ext, displayName) {
        if (text.length > 200_000) { spans = emptyList(); return@LaunchedEffect }
        if (text.length > 40_000) delay(250) else if (text.length > 15_000) delay(120)
        val t = text
        spans = withContext(Dispatchers.Default) { tokenizeEditor(t, ext, displayName) }
    }
    val bracket = remember(text, cursor, spans) { bracketPairAt(text, cursor, spans) }
    val effectiveFind = if (showFind) find else ""
    val matchCount = remember(text, effectiveFind, matchCase, wholeWord) {
        if (effectiveFind.isEmpty()) 0
        else countMatches(text, effectiveFind, matchCase, wholeWord)
    }
    val matchOrdinal = remember(text, effectiveFind, matchCase, wholeWord, value.selection) {
        val sel = value.selection
        if (effectiveFind.isEmpty() || sel.length != effectiveFind.length ||
            sel.end > text.length ||
            !text.regionMatches(sel.start, effectiveFind, 0, effectiveFind.length,
                ignoreCase = !matchCase) ||
            (wholeWord && !isWholeWordAt(text, sel.start, effectiveFind.length))) 0
        else countMatches(text, effectiveFind, matchCase, wholeWord, before = sel.start) + 1
    }
    // No cursor-dependent keys here: cursor moves must never rebuild the
    // whole AnnotatedString. Current line / bracket are drawBehind overlays.
    val annotated = remember(
        text, spans, canHighlight, liteHighlight, pal,
        effectiveFind, matchCase, wholeWord
    ) {
        buildEditorText(
            text, if (canHighlight) spans else emptyList(), pal,
            effectiveFind, matchCase, wholeWord, lite = liteHighlight)
    }

    fun jumpTo(index: Int, selectLength: Int) {
        val i = index.coerceIn(0, text.length)
        value = value.copy(selection = androidx.compose.ui.text.TextRange(
            i, (i + selectLength).coerceAtMost(text.length)))
        val lineHeightPx = with(density) { (fontSize * 1.35f).sp.toPx() }
        val layout = layoutHolder[0]?.takeIf { it.layoutInput.text.text == text }
        val top = if (layout != null) layout.getLineTop(layout.getLineForOffset(i))
                  else lineStarts.binarySearch(i).let {
                      (if (it >= 0) it else -it - 2).coerceAtLeast(0) } * lineHeightPx
        scope.launch {
            scroll.animateScrollTo((top - lineHeightPx * 3).toInt().coerceAtLeast(0))
        }
    }
    fun findNext(forward: Boolean) {
        if (find.isEmpty()) return
        val idx = if (forward) {
            val from = if (value.selection.length == find.length) value.selection.end
                       else value.selection.start
            nextMatch(text, find, from, matchCase, wholeWord)
                .let { if (it >= 0) it else nextMatch(text, find, 0, matchCase, wholeWord) }
        } else {
            prevMatch(text, find, value.selection.start, matchCase, wholeWord)
                .let { if (it >= 0) it
                       else prevMatch(text, find, text.length, matchCase, wholeWord) }
        }
        if (idx >= 0) jumpTo(idx, find.length)
    }
    fun replaceCurrent() {
        if (find.isEmpty()) return
        val sel = value.selection
        val isMatch = sel.length == find.length && sel.end <= text.length &&
            text.regionMatches(sel.start, find, 0, find.length, ignoreCase = !matchCase) &&
            (!wholeWord || isWholeWordAt(text, sel.start, find.length))
        if (!isMatch) { findNext(true); return }
        val newText = text.replaceRange(sel.start, sel.end, repl)
        // Advance to the next match in the new text (wrapping), like MP/Sora.
        val next = nextMatch(newText, find, sel.start + repl.length, matchCase, wholeWord)
            .let { if (it >= 0) it else nextMatch(newText, find, 0, matchCase, wholeWord) }
        val selection = if (next >= 0)
            androidx.compose.ui.text.TextRange(next, next + find.length)
        else androidx.compose.ui.text.TextRange(sel.start + repl.length)
        applyEdit(TextFieldValue(newText, selection), forceUndo = true)
        if (next >= 0) {
            val lineHeightPx = with(density) { (fontSize * 1.35f).sp.toPx() }
            val line = newText.take(next).count { it == '\n' }
            scope.launch {
                scroll.animateScrollTo(
                    ((line - 3).coerceAtLeast(0) * lineHeightPx).toInt())
            }
        }
    }
    fun replaceAll() {
        if (find.isEmpty()) return
        val sb = StringBuilder(text.length)
        var i = 0
        var m = nextMatch(text, find, 0, matchCase, wholeWord)
        if (m < 0) return
        while (m >= 0) {
            sb.append(text, i, m).append(repl)
            i = m + find.length
            m = nextMatch(text, find, i, matchCase, wholeWord)
        }
        sb.append(text, i, text.length)
        val newText = sb.toString()
        // Clamp the old selection: it can point past the end after shrinking.
        val sel = value.selection
        val clamped = androidx.compose.ui.text.TextRange(
            sel.start.coerceAtMost(newText.length), sel.end.coerceAtMost(newText.length))
        applyEdit(TextFieldValue(newText, clamped), forceUndo = true)
    }

    var confirmExit by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(handleBack && dirty) { confirmExit = true }

    toolMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { toolMessage = null },
            title = { Text(displayName) },
            text = { Text(msg) },
            confirmButton = { TextButton({ toolMessage = null }) { Text("OK") } }
        )
    }
    pendingEncoding?.let { enc ->
        AlertDialog(
            onDismissRequest = { pendingEncoding = null },
            title = { Text("Reload as $enc?") },
            text = { Text("Unsaved changes will be lost when the file is re-read as $enc.") },
            confirmButton = {
                TextButton({ pendingEncoding = null; onReloadEncoding?.invoke(enc) }) {
                    Text("Reload")
                }
            },
            dismissButton = { TextButton({ pendingEncoding = null }) { Text("Cancel") } }
        )
    }
    if (showXmlTree) {
        val check = remember(text) { checkXml(text) }
        AlertDialog(
            onDismissRequest = { showXmlTree = false },
            title = { Text("XML tree") },
            text = {
                Column {
                    if (check.error != null) Text(
                        "Structure error on line ${check.errorLine}: ${check.error}",
                        color = scheme.error,
                        style = MaterialTheme.typography.bodySmall)
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(check.nodes, key = { it.offset }) { node ->
                            Text(
                                "  ".repeat(node.depth) + "<" + node.tag + ">" +
                                    (if (node.label.isNotEmpty()) "  " + node.label else "") +
                                    "   :" + node.line,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                                    .clickable { showXmlTree = false; jumpTo(node.offset, 0) }
                                    .padding(vertical = 3.dp)
                            )
                        }
                    }
                    Text("Tap an element to jump to it.",
                        style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = { TextButton({ showXmlTree = false }) { Text("Close") } }
        )
    }
    if (showManifest) {
        val hints = remember(text) { manifestHints(text) }
        AlertDialog(
            onDismissRequest = { showManifest = false },
            title = { Text("Manifest hints") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    hints.forEach { h ->
                        Text("• $h", style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 2.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Insert at cursor:", style = MaterialTheme.typography.labelLarge)
                    TextButton({
                        val snippet = "<uses-permission android:name=\"android.permission.INTERNET\" />\n"
                        applyEdit(
                            TextFieldValue(
                                text.replaceRange(cursor, cursor, snippet),
                                androidx.compose.ui.text.TextRange(cursor + snippet.length)),
                            forceUndo = true)
                        showManifest = false
                    }) { Text("uses-permission (INTERNET)") }
                    TextButton({
                        val snippet = "<activity\n    android:name=\".MainActivity\"\n" +
                            "    android:exported=\"true\" />\n"
                        applyEdit(
                            TextFieldValue(
                                text.replaceRange(cursor, cursor, snippet),
                                androidx.compose.ui.text.TextRange(cursor + snippet.length)),
                            forceUndo = true)
                        showManifest = false
                    }) { Text("activity (exported)") }
                }
            },
            confirmButton = { TextButton({ showManifest = false }) { Text("Close") } }
        )
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("Save changes?") },
        text = { Text("$displayName has changes that are not saved.") },
        confirmButton = { TextButton({ confirmExit = false; save { onExit() } }) { Text("Save") } },
        dismissButton = {
            Row {
                TextButton({ confirmExit = false }) { Text("Cancel") }
                TextButton({ confirmExit = false; onExit() }) { Text("Discard") }
            }
        }
    )
    gotoLine?.let { g ->
        AlertDialog(
            onDismissRequest = { gotoLine = null },
            title = { Text("Go to line") },
            text = {
                OutlinedTextField(g, { gotoLine = it.filter { ch -> ch.isDigit() || ch == ':' } },
                    singleLine = true, label = { Text("Line[:column] (1-$totalLines)") })
            },
            confirmButton = {
                TextButton({
                    val parts = g.split(":")
                    val target = (parts.getOrNull(0)?.toIntOrNull() ?: 1).coerceIn(1, totalLines)
                    val col = (parts.getOrNull(1)?.toIntOrNull() ?: 1).coerceAtLeast(1)
                    val start = lineStarts[target - 1]
                    val end = if (target < totalLines) lineStarts[target] - 1 else text.length
                    gotoLine = null
                    jumpTo(minOf(start + col - 1, end), 0)
                }) { Text("Go") }
            },
            dismissButton = { TextButton({ gotoLine = null }) { Text("Cancel") } }
        )
    }

    Column(Modifier.fillMaxSize()) {
        ViewerBar(displayName + if (dirty) " •" else "",
            onBack = { if (dirty) confirmExit = true else onExit() }) {
            IconButton({ undo() }, enabled = undoStack.isNotEmpty()) { Icon(Icons.Rounded.Undo, "Undo") }
            IconButton({ redo() }, enabled = redoStack.isNotEmpty()) { Icon(Icons.Rounded.Redo, "Redo") }
            IconButton({ showFind = !showFind }) { Icon(Icons.Rounded.FindReplace, "Find & replace") }
            IconButton({ save() }, enabled = dirty && !saving) { Icon(Icons.Rounded.Save, "Save") }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Editor options") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(if (wrap) "Word wrap: On" else "Word wrap: Off") },
                        onClick = { wrap = !wrap; menu = false })
                    DropdownMenuItem(text = { Text(if (highlight) "Syntax highlight: On" else "Syntax highlight: Off") },
                        onClick = { highlight = !highlight; menu = false })
                    DropdownMenuItem(text = { Text(if (indentGuides) "Indent guides: On" else "Indent guides: Off") },
                        onClick = { indentGuides = !indentGuides; menu = false })
                    DropdownMenuItem(text = { Text("Go to line…") },
                        onClick = { gotoLine = ""; menu = false })
                    if (onOpenFile != null) DropdownMenuItem(
                        text = { Text("Open file in new tab…") },
                        onClick = { menu = false; onOpenFile() })
                    DropdownMenuItem(text = { Text("Fold block at cursor") },
                        onClick = {
                            menu = false
                            val ranges = computeFoldRanges(
                                text, editorLanguage(ext, displayName))
                            // Innermost block containing the cursor line.
                            val start = ranges.entries
                                .filter { curLineIdx in it.key..it.value }
                                .maxByOrNull { it.key }?.key
                            if (start == null) {
                                Toast.makeText(ctx, "No brace block at cursor",
                                    Toast.LENGTH_SHORT).show()
                            } else {
                                if (start !in foldedStarts) foldedStarts.add(start)
                                foldMode = true
                            }
                        })
                    DropdownMenuItem(
                        text = { Text(if (foldMode) "Folded view: On" else "Folded view: Off") },
                        onClick = { foldMode = !foldMode; menu = false })
                    DropdownMenuItem(text = { Text("Unfold all") },
                        enabled = foldedStarts.isNotEmpty(),
                        onClick = { foldedStarts.clear(); menu = false })
                    val langNow = editorLanguage(ext, displayName)
                    if (langNow == "XML" || langNow == "JSON" || langNow == "HTML") {
                        DropdownMenuItem(text = { Text("Format $langNow") },
                            onClick = {
                                menu = false
                                val formatted = if (langNow == "JSON") formatJson(text)
                                    else formatXml(text)
                                if (formatted == null) {
                                    toolMessage = if (langNow == "JSON")
                                        "Cannot format: " + (jsonError(text) ?: "invalid JSON")
                                    else {
                                        val c = checkXml(text)
                                        "Cannot format: ${c.error} (line ${c.errorLine})"
                                    }
                                } else if (formatted == text) {
                                    toolMessage = "Already formatted."
                                } else {
                                    applyEdit(
                                        TextFieldValue(formatted,
                                            androidx.compose.ui.text.TextRange(
                                                cursor.coerceAtMost(formatted.length))),
                                        forceUndo = true)
                                    toolMessage = "Formatted. Undo restores the previous text."
                                }
                            })
                        DropdownMenuItem(text = { Text("Validate $langNow") },
                            onClick = {
                                menu = false
                                if (langNow == "JSON") {
                                    val err = jsonError(text)
                                    toolMessage = err?.let { "Invalid JSON: $it" }
                                        ?: "Valid JSON."
                                } else {
                                    val c = checkXml(text)
                                    if (c.error == null) {
                                        toolMessage = "XML structure OK: ${c.nodes.size} elements, " +
                                            "all tags closed. (Attribute syntax and entities " +
                                            "are not checked.)"
                                    } else {
                                        toolMessage = "XML error on line ${c.errorLine}: ${c.error}"
                                        val off = lineStarts.getOrElse(c.errorLine - 1) { 0 }
                                        jumpTo(off, 0)
                                    }
                                }
                            })
                    }
                    if (langNow == "XML" || langNow == "HTML") {
                        DropdownMenuItem(text = { Text("XML tree…") },
                            onClick = { menu = false; showXmlTree = true })
                    }
                    if (displayName == "AndroidManifest.xml") {
                        DropdownMenuItem(text = { Text("Manifest hints…") },
                            onClick = { menu = false; showManifest = true })
                    }
                    if (fileBacked) {
                        DropdownMenuItem(
                            text = { Text(if (backupOnSave) "Backup (.bak) on save: On"
                                else "Backup (.bak) on save: Off") },
                            onClick = { backupOnSave = !backupOnSave; menu = false })
                        listOf("UTF-8", "UTF-16", "ISO-8859-1").forEach { enc ->
                            DropdownMenuItem(
                                text = { Text((if (encoding == enc) "✓ " else "") +
                                    "Encoding: $enc" + if (encoding == enc) "" else " (reload)") },
                                onClick = {
                                    menu = false
                                    if (encoding != enc) {
                                        if (dirty) pendingEncoding = enc
                                        else onReloadEncoding?.invoke(enc)
                                    }
                                })
                        }
                    }
                    DropdownMenuItem(text = { Text("Font size: $fontSize  (+)") },
                        onClick = { fontSize = (fontSize + 1).coerceAtMost(20) })
                    DropdownMenuItem(text = { Text("Font size: $fontSize  (−)") },
                        onClick = { fontSize = (fontSize - 1).coerceAtLeast(10) })
                }
            }
        }
        if (showFind) Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(find, { find = it }, label = { Text("Find") }, singleLine = true, modifier = Modifier.weight(1f))
                IconButton({ findNext(false) }, enabled = matchCount > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "Previous match") }
                IconButton({ findNext(true) }, enabled = matchCount > 0) { Icon(Icons.Rounded.KeyboardArrowDown, "Next match") }
                Text(
                    when {
                        find.isEmpty() -> ""
                        matchOrdinal > 0 -> "$matchOrdinal/$matchCount"
                        else -> "$matchCount"
                    },
                    style = MaterialTheme.typography.labelMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(repl, { repl = it }, label = { Text("Replace") }, singleLine = true, modifier = Modifier.weight(1f))
                TextButton({ replaceCurrent() }, enabled = matchCount > 0) { Text("Replace") }
                TextButton({ replaceAll() }, enabled = matchCount > 0) { Text("All") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ matchCase = !matchCase }) {
                    Text((if (matchCase) "✓ " else "") + "Match case",
                        color = if (matchCase) scheme.primary else scheme.onSurfaceVariant)
                }
                TextButton({ wholeWord = !wholeWord }) {
                    Text((if (wholeWord) "✓ " else "") + "Whole word",
                        color = if (wholeWord) scheme.primary else scheme.onSurfaceVariant)
                }
            }
        }
        when {
            !loaded -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            tooBig -> Text(
                "File is larger than 2 MB, so it was not loaded into the editor " +
                    "(this protects memory on 4 GB phones). Open it with another " +
                    "app, or split it into smaller parts first.",
                Modifier.padding(16.dp))
            loadError != null -> Text("Cannot open this file: $loadError", Modifier.padding(16.dp))
            else -> {
                val lineHeight = (fontSize * 1.35f).sp
                val gutterWidth = (16f + totalLines.toString().length * fontSize * 0.62f).dp
                // Keyboard-open lag, root causes fixed here:
                // 1. The gutter used to be a document-height Text (thousands of
                //    wrapped rows) in a translated layer: every IME resize
                //    frame re-measured it and every scroll frame moved that
                //    huge layer. It is now a viewport Canvas that draws ONLY
                //    the visible line numbers, reading scroll in draw phase.
                // 2. The current-line/bracket/indent overlay used to be
                //    drawBehind on the scrolled (document-height) field and
                //    read scroll.value there, invalidating the whole content
                //    draw on every scroll frame. It now sits on the
                //    viewport-sized Box behind the field.
                // 3. No KeyboardOptions meant autocorrect/suggestions on: the
                //    IME kept a composing region + suggestion strip over a
                //    76K-char document. Code editors must disable that.
                val textMeasurer = rememberTextMeasurer()
                val gutterCache = remember(fontSize) { HashMap<Int, TextLayoutResult>() }
                val gutterStyle = remember(fontSize, pal) {
                    TextStyle(fontFamily = FontFamily.Monospace, fontSize = fontSize.sp,
                        lineHeight = lineHeight, color = pal.comment)
                }
                if (foldMode) {
                    // Read-only folded view: brace blocks collapse to their
                    // first line. Folding is view-only and never changes
                    // the text; "Edit" returns to the normal editor.
                    val foldRanges = remember(text, ext, displayName) {
                        computeFoldRanges(text, editorLanguage(ext, displayName))
                    }
                    val foldLines = remember(text) { text.split('\n') }
                    val hidden = remember(foldRanges, foldedStarts.toList(), totalLines) {
                        val h = BooleanArray(totalLines)
                        for (start in foldedStarts) {
                            val end = foldRanges[start] ?: continue
                            for (l in (start + 1)..minOf(end, totalLines - 1)) h[l] = true
                        }
                        h
                    }
                    val visibleLines = remember(hidden) {
                        (0 until totalLines).filter { !hidden[it] }
                    }
                    Column(Modifier.weight(1f).background(scheme.surface)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Folded view (read-only). Tap a folded line to " +
                                    "unfold; long-press a \u25BE line to fold it.",
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant)
                            TextButton({ foldedStarts.clear() },
                                enabled = foldedStarts.isNotEmpty()) {
                                Text("Unfold all")
                            }
                            Button({ foldMode = false }) { Text("Edit") }
                        }
                        HorizontalDivider(color = scheme.outlineVariant)
                        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                            items(visibleLines, key = { it }) { lineIdx ->
                                val rangeEnd = foldRanges[lineIdx]
                                val isFolded = lineIdx in foldedStarts && rangeEnd != null
                                val lineText = foldLines.getOrElse(lineIdx) { "" }
                                Row(
                                    Modifier.fillMaxWidth()
                                        .background(
                                            if (lineIdx == curLineIdx) pal.currentLine
                                            else Color.Transparent)
                                        .combinedClickable(
                                            onClick = {
                                                if (isFolded) foldedStarts.remove(lineIdx)
                                            },
                                            onLongClick = {
                                                if (rangeEnd != null && !isFolded)
                                                    foldedStarts.add(lineIdx)
                                            })
                                        .padding(horizontal = 8.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        (lineIdx + 1).toString()
                                            .padStart(totalLines.toString().length),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = fontSize.sp, lineHeight = lineHeight,
                                        color = pal.comment)
                                    Text(
                                        when {
                                            isFolded -> " \u25B8 "
                                            rangeEnd != null -> " \u25BE "
                                            else -> "   "
                                        },
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = fontSize.sp, lineHeight = lineHeight,
                                        color = scheme.primary)
                                    Text(
                                        if (isFolded)
                                            lineText + "  \u2026 }  (" +
                                                (rangeEnd!! - lineIdx) + " lines hidden)"
                                        else lineText,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = fontSize.sp, lineHeight = lineHeight,
                                        color = scheme.onSurface)
                                }
                            }
                        }
                    }
                } else
                Row(Modifier.weight(1f).background(scheme.surface).clipToBounds()) {
                  Canvas(Modifier.width(gutterWidth).fillMaxHeight()
                        .background(scheme.surfaceContainerLow)) {
                    val lh = lineHeight.toPx()
                    val topPad = 4.dp.toPx()
                    val scrollPx = scroll.value.toFloat()
                    val rows = visualStartsState.value
                        .takeIf { it.isNotEmpty() } ?: lineStarts
                    // Current-line highlight (visual row of cursor line).
                    val curRow = rows.binarySearch(lineStart)
                    if (curRow >= 0) {
                        drawRect(pal.currentLine,
                            Offset(0f, topPad + curRow * lh - scrollPx),
                            Size(size.width, lh))
                    }
                    drawLine(scheme.outlineVariant,
                        Offset(size.width - 0.5f, 0f),
                        Offset(size.width - 0.5f, size.height),
                        strokeWidth = 1.dp.toPx())
                    if (lh > 0f && rows.isNotEmpty()) {
                        val firstRow = (((scrollPx - topPad) / lh).toInt() - 1)
                            .coerceIn(0, rows.lastIndex)
                        val lastRow = (((scrollPx - topPad + size.height) / lh).toInt() + 1)
                            .coerceIn(firstRow, rows.lastIndex)
                        // Logical line of firstRow, then walk forward.
                        var logical = lineStarts.binarySearch(rows[firstRow])
                            .let { if (it >= 0) it else -it - 2 }.coerceAtLeast(0)
                        for (row in firstRow..lastRow) {
                            val start = rows[row]
                            while (logical + 1 < lineStarts.size &&
                                lineStarts[logical + 1] <= start) logical++
                            if (lineStarts[logical] != start) continue
                            val num = logical + 1
                            val laid = gutterCache.getOrPut(num) {
                                textMeasurer.measure(num.toString(), gutterStyle)
                            }
                            drawText(laid, topLeft = Offset(
                                size.width - 8.dp.toPx() - laid.size.width,
                                topPad + row * lh - scrollPx))
                        }
                    }
                  }
                    val transformation = remember(annotated) {
                        VisualTransformation { TransformedText(annotated, OffsetMapping.Identity) }
                    }
                    // Viewport Box: overlay drawBehind is viewport-sized and
                    // reads scroll in draw phase only (draw invalidation of
                    // one viewport, never recomposition / document redraw).
                    Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()
                        .drawBehind {
                            val dx = 4.dp.toPx()
                            val dy = 4.dp.toPx() - scroll.value
                            val layout = layoutHolder[0]
                                ?.takeIf { it.layoutInput.text.length == text.length }
                            if (layout != null) {
                                val vFirst = layout.getLineForOffset(lineStart)
                                val vLast = layout.getLineForOffset(
                                    maxOf(lineStart, lineEnd - 1))
                                drawRect(pal.currentLine,
                                    Offset(dx, dy + layout.getLineTop(vFirst)),
                                    Size(size.width,
                                        layout.getLineBottom(vLast) -
                                            layout.getLineTop(vFirst)))
                                bracket?.let { (a, b) ->
                                    if (b >= 0) {
                                        drawRect(pal.bracketBg,
                                            layout.getBoundingBox(a).topLeft + Offset(dx, dy),
                                            layout.getBoundingBox(a).size)
                                        drawRect(pal.bracketBg,
                                            layout.getBoundingBox(b).topLeft + Offset(dx, dy),
                                            layout.getBoundingBox(b).size)
                                    } else if (a in text.indices) {
                                        drawRect(pal.unmatchedBg,
                                            layout.getBoundingBox(a).topLeft + Offset(dx, dy),
                                            layout.getBoundingBox(a).size)
                                    }
                                }
                                if (indentGuides) {
                                    withTransform({ translate(dx, dy) }) {
                                        drawIndentGuides(
                                            layout, text, lineStarts,
                                            visualStartsState.value, pal.guide,
                                            visibleTop = scroll.value - 4.dp.toPx(),
                                            visibleBottom = scroll.value - 4.dp.toPx() +
                                                size.height)
                                    }
                                }
                            }
                        }) {
                    CompositionLocalProvider(
                        LocalTextSelectionColors provides TextSelectionColors(
                            handleColor = scheme.primary,
                            backgroundColor = scheme.primary.copy(alpha = 0.28f))
                    ) {
                        BasicTextField(value, { applyEdit(it) },
                            Modifier.fillMaxSize()
                                .verticalScroll(scroll)
                                .then(if (wrap) Modifier else Modifier.horizontalScrollCompat()),
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = fontSize.sp,
                                lineHeight = lineHeight, color = scheme.onSurface),
                            cursorBrush = SolidColor(scheme.primary),
                            // No autocorrect / suggestions / composing region
                            // over a huge document: that IME work was a major
                            // keyboard-open stutter source. KeyboardType.Text
                            // keeps Bangla and other scripts typeable.
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Text,
                                autoCorrect = false),
                            visualTransformation = transformation,
                            onTextLayout = { layout ->
                                layoutHolder[0] = layout
                                // Only rebuild visual starts when the shape
                                // actually changed; this callback fires on
                                // every IME-resize layout pass.
                                val prev = visualStartsState.value
                                if (prev.size != layout.lineCount ||
                                    (layout.lineCount > 0 &&
                                        prev.getOrElse(layout.lineCount - 1) { -1 } !=
                                            layout.getLineStart(layout.lineCount - 1))) {
                                    val starts = IntArray(layout.lineCount) {
                                        layout.getLineStart(it) }
                                    if (!starts.contentEquals(prev))
                                        visualStartsState.value = starts
                                }
                            },
                            decorationBox = { inner ->
                                Box(Modifier.padding(
                                    start = 4.dp, top = 4.dp, end = 4.dp,
                                    bottom = 160.dp)) { inner() }
                            })
                    }
                    }
                }

                HorizontalDivider(color = scheme.outlineVariant)
                // Status strip sits fully above the system navigation/gesture
                // bar: the strip's own background extends to the screen edge,
                // the text is padded up by the real navigationBars inset.
                Surface(color = scheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Text(
                            "Ln $curLine, Col $curCol   •   $totalLines lines   •   ${text.length} chars   •   " +
                                editorLanguage(ext, displayName) +
                                (if (fileBacked) "   •   $encoding" +
                                    (if (backupOnSave) "   •   .bak on save" else "") else "") +
                                (if (value.selection.length > 0) "   •   sel ${value.selection.length}" else "") +
                                when {
                                    highlight && text.length > 200_000 -> "   •   highlight off (large file)"
                                    highlight && liteHighlight -> "   •   highlight lite (large file)"
                                    else -> ""
                                },
                            Modifier.clickable { gotoLine = "" }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                        Spacer(Modifier.navigationBarsPadding())
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.horizontalScrollCompat(): Modifier = this.then(Modifier.horizontalScroll(rememberScrollState()))
