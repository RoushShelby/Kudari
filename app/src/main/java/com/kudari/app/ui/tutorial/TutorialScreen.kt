package com.kudari.app.ui.tutorial

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.ui.components.rememberReduceMotion
import com.kudari.app.ui.screens.FullScreenDialog
import com.kudari.app.ui.screens.GarageAccent
import com.kudari.app.ui.screens.GarageFont
import com.kudari.app.ui.screens.GarageInk
import com.kudari.app.ui.screens.GarageLine
import com.kudari.app.ui.screens.GarageMuted
import com.kudari.app.ui.screens.GarageOnAccent
import com.kudari.app.ui.screens.GaragePanel
import com.kudari.app.ui.screens.GarageSlant
import com.kudari.app.ui.screens.GarageText
import com.kudari.app.ui.screens.garageCase
import com.kudari.app.ui.theme.kudariShape
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The tutorial over the whole screen: the list of chapters first, then their pages. */
@Composable
fun TutorialDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val still = rememberReduceMotion()
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { Tutorial.pages.size }
    var showList by rememberSaveable { mutableStateOf(true) }
    var read by remember { mutableStateOf(Tutorial.read(context)) }

    fun go(page: Int) {
        scope.launch { if (still) pager.scrollToPage(page) else pager.animateScrollToPage(page) }
    }
    FullScreenDialog(
        onDismiss = {
            when {
                showList -> onClose()
                pager.currentPage > 0 -> go(pager.currentPage - 1)
                else -> showList = true
            }
        }
    ) {
        if (showList) {
            TutorialChapters(
                read = read,
                onOpen = { chapter ->
                    pager.requestScrollToPage(Tutorial.firstPageOf(chapter))
                    showList = false
                },
                onSkip = onClose
            )
        } else {
            TutorialPages(
                pager = pager,
                onGo = ::go,
                onChapters = { showList = true },
                onRead = { chapter ->
                    if (chapter.key !in read) {
                        Tutorial.markRead(context, chapter.key)
                        read = read + chapter.key
                    }
                },
                onClose = onClose
            )
        }
    }
}

/** Every chapter with a tick on the ones already read, so the driver can take just the one they need. */
@Composable
internal fun TutorialChapters(read: Set<String>, onOpen: (TutorialChapter) -> Unit, onSkip: () -> Unit) {
    val next = Tutorial.nextChapter(read)
    val scroll = rememberScrollState()
    val startLabel = when {
        read.isEmpty() -> "Start"
        read.size >= Tutorial.chapters.size -> "Start over"
        else -> "Continue"
    }
    TutorialFrame(Modifier.testTag("tutorial_chapters")) { wide ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp)) {
            TutorialTitle("Learn Kudari", Modifier.weight(1f))
            if (wide) StartButton(startLabel, Modifier.width(160.dp)) { onOpen(next) }
            SkipButton(onSkip)
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .weight(1f)
                .fadeWhenMoreBelow(scroll)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                "Go through it all, pick what you want to know, or skip it. It's always in Settings > About & Updates.",
                color = GarageMuted,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                modifier = Modifier.padding(bottom = 4.dp)
            )
            if (wide) {
                Tutorial.chapters.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { ChapterRow(it, it.key in read, Modifier.weight(1f)) { onOpen(it) } }
                        if (pair.size == 1) Box(Modifier.weight(1f))
                    }
                }
            } else {
                Tutorial.chapters.forEach { ChapterRow(it, it.key in read) { onOpen(it) } }
            }
        }
        if (!wide) StartButton(startLabel, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) { onOpen(next) }
    }
}

@Composable
private fun ChapterRow(chapter: TutorialChapter, read: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = kudariShape(12.dp),
        color = GaragePanel,
        border = BorderStroke(1.dp, GarageLine),
        modifier = modifier
            .fillMaxWidth()
            .testTag("tutorial_chapter_${chapter.key}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Icon(chapter.icon, contentDescription = null, tint = GarageAccent, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(chapter.title, color = GarageText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(chapter.blurb, color = GarageMuted, fontSize = 13.sp, lineHeight = 17.sp)
            }
            if (read) Icon(Icons.Rounded.CheckCircle, contentDescription = "Read", tint = GarageAccent, modifier = Modifier.size(20.dp))
        }
    }
}

/** The pages of every chapter in one row, so Next carries on into the next chapter. */
@Composable
internal fun TutorialPages(
    pager: PagerState,
    onGo: (Int) -> Unit,
    onChapters: () -> Unit,
    onRead: (TutorialChapter) -> Unit,
    onClose: () -> Unit
) {
    val at = pager.currentPage
    val chapter = Tutorial.pages[at].first
    val inChapter = at - Tutorial.firstPageOf(chapter)
    val isLast = at == Tutorial.pages.lastIndex

    LaunchedEffect(pager.settledPage) {
        val settled = Tutorial.pages[pager.settledPage]
        if (settled.second == settled.first.pages.last()) onRead(settled.first)
    }
    TutorialFrame(Modifier.testTag("tutorial_pages")) { wide ->
        val steps = @Composable { modifier: Modifier ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
                if (at > 0) {
                    OutlinedButton(
                        onClick = { onGo(at - 1) },
                        shape = kudariShape(12.dp),
                        border = BorderStroke(1.dp, GarageLine),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("tutorial_back")
                    ) { Text("Back", color = GarageText) }
                }
                StartButton(if (isLast) "Done" else "Next", Modifier.weight(1f), "tutorial_next") {
                    if (isLast) onClose() else onGo(at + 1)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
            IconButton(onClick = onChapters, modifier = Modifier.testTag("tutorial_all_chapters")) {
                Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, contentDescription = "All chapters", tint = GarageText)
            }
            Column(Modifier.weight(1f)) {
                Text(chapter.title, color = GarageText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
                Text(
                    "Chapter ${Tutorial.chapters.indexOf(chapter) + 1} of ${Tutorial.chapters.size}",
                    color = GarageMuted,
                    fontSize = 12.sp
                )
            }
            if (wide) steps(Modifier.width(240.dp))
            SkipButton(onClose)
        }
        ChapterProgress(chapter.pages.size, inChapter)
        HorizontalPager(pager, Modifier.weight(1f)) { i -> TutorialPageBody(Tutorial.pages[i].second, wide) }
        if (!wide) steps(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp))
    }
}

/** One bar for each page of the chapter, filled up to the page on screen. */
@Composable
private fun ChapterProgress(count: Int, at: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Page ${at + 1} of $count" }
    ) {
        repeat(count) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(if (i <= at) GarageAccent else GarageLine)
            )
        }
    }
}

@Composable
internal fun TutorialPageBody(page: TutorialPage, wide: Boolean) = BoxWithConstraints {
    val scroll = rememberScrollState()
    if (wide) {
        // Whole beside the text, so nothing under the picture has to be looked for.
        val room = maxHeight - 20.dp - PICTURE_PADDING * 2 - if (page.tryIt != null) 36.dp else 0.dp
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
            ) { PicturePanel(page, room) }
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .fadeWhenMoreBelow(scroll)
                    .verticalScroll(scroll)
            ) { PageText(page) }
        }
    } else {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .fadeWhenMoreBelow(scroll)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.widthIn(max = 560.dp)) {
                PicturePanel(page, this@BoxWithConstraints.maxHeight * PICTURE_SHARE)
                PageText(page)
            }
        }
    }
}

private val PICTURE_PADDING = 14.dp

/** The most of an upright page a picture may take, so its text shows without scrolling on small phones too. */
private const val PICTURE_SHARE = 0.4f

/** Draws the content smaller, all of it, when it is taller than [room] at the width it has. */
private fun Modifier.shrinkToFit(room: Dp) = layout { measurable, constraints ->
    val content = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val scale = (room.toPx() / content.height).coerceAtMost(1f)
    layout((content.width * scale).roundToInt(), (content.height * scale).roundToInt()) {
        content.placeWithLayer(0, 0) {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}

/** Lets the bottom edge fade out while there is more to scroll to, so it doesn't look cut off. */
@Composable
private fun Modifier.fadeWhenMoreBelow(scroll: ScrollState): Modifier {
    val ink = GarageInk
    return drawWithContent {
        drawContent()
        if (scroll.canScrollForward) {
            val fade = 36.dp.toPx()
            val top = size.height - fade
            drawRect(Brush.verticalGradient(listOf(ink.copy(alpha = 0f), ink), top, size.height), Offset(0f, top), Size(size.width, fade))
        }
    }
}

@Composable
private fun PicturePanel(page: TutorialPage, room: Dp) {
    Surface(shape = kudariShape(16.dp), color = GaragePanel, border = BorderStroke(1.dp, GarageLine), modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = minOf(190.dp, room + PICTURE_PADDING * 2))
                    .padding(PICTURE_PADDING)
                    .testTag("tutorial_picture")
            ) {
                // Very large text doesn't fit inside the app's signs and cards. The page's own text still grows.
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.1f))) {
                    Box(Modifier.shrinkToFit(room)) { TutorialPictureView(page.picture) }
                }
            }
            page.tryIt?.let { TryIt(it) }
        }
    }
}

@Composable
private fun TryIt(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
    ) {
        Icon(Icons.Rounded.TouchApp, contentDescription = null, tint = GarageAccent, modifier = Modifier.size(18.dp))
        Text(text, color = GarageAccent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
private fun PageText(page: TutorialPage) {
    TutorialTitle(page.title, Modifier.padding(top = 4.dp))
    Text(page.body, color = GarageText, fontSize = 16.sp, lineHeight = 23.sp)
    page.points.forEach { point ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .size(6.dp)
                    .background(GarageAccent, CircleShape)
            )
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = GarageText, fontWeight = FontWeight.SemiBold)) { append(point.lead) }
                    append(" ")
                    append(point.text)
                },
                color = GarageMuted,
                fontSize = 15.sp,
                lineHeight = 21.sp
            )
        }
    }
}

/** A heading in the app's own style. It wraps, so large text is never cut off. */
@Composable
private fun TutorialTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        garageCase(text),
        color = GarageText,
        fontFamily = GarageFont,
        fontWeight = FontWeight.ExtraBold,
        fontStyle = GarageSlant,
        fontSize = 28.sp,
        lineHeight = 32.sp,
        modifier = modifier.semantics { heading() }
    )
}

@Composable
private fun SkipButton(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.testTag("tutorial_skip")) {
        Text("Skip", color = GarageMuted, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

@Composable
private fun StartButton(label: String, modifier: Modifier, tag: String = "tutorial_start", onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
        shape = kudariShape(12.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(tag)
    ) { Text(label, fontWeight = FontWeight.Bold, fontSize = 17.sp) }
}

/** The whole screen inside the system bars. [content] is told whether the phone is sideways. */
@Composable
private fun TutorialFrame(modifier: Modifier, content: @Composable ColumnScope.(wide: Boolean) -> Unit) {
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .displayCutoutPadding()
    ) {
        val wide = maxWidth > maxHeight
        Column { content(wide) }
    }
}
