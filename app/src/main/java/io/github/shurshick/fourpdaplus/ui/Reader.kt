package io.github.shurshick.fourpdaplus.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import io.github.shurshick.fourpdaplus.data.Page
import io.github.shurshick.fourpdaplus.data.PageKey
import io.github.shurshick.fourpdaplus.data.PageKind
import io.github.shurshick.fourpdaplus.data.TOPIC_POST_STYLES
import io.github.shurshick.fourpdaplus.data.postTarget
import org.jsoup.nodes.Entities

private data class ReaderDocument(val html: String, val followLatest: Int, val topicUrl: String?, val collapseFirst: Boolean)

private val topicPostId = Regex("""\d{1,15}""")
private const val VISIBLE_TOPIC_POST = """
(() => {
    for (const post of document.querySelectorAll('section.forum-post[id^=entry]')) {
        const bounds = post.getBoundingClientRect();
        if (bounds.bottom > 1 && bounds.top < window.innerHeight) return post.id.slice(5);
    }
    return '';
})()
"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun Reader(
    page: Page.Reader,
    key: PageKey,
    onLink: (String) -> Unit,
    modifier: Modifier,
    onReady: (WebView?) -> Unit,
    showTitle: Boolean = true,
    followLatest: Int = 0,
    topicUrl: String? = null,
    onVisiblePost: (String, String, Long) -> Unit = { _, _, _ -> },
    quoteSelection: ((String, String) -> Unit)? = null,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val background = colors.background.toArgb()
    val ink = colors.onBackground.toArgb().css()
    val link = colors.primary.toArgb().css()
    val muted = colors.onSurfaceVariant.toArgb().css()
    val line = colors.outlineVariant.toArgb().css()
    val surface = colors.surfaceContainer.toArgb().css()
    val accent = colors.primary.toArgb().css()
    val accentInk = colors.onPrimary.toArgb().css()
    var photo by remember(key) { mutableStateOf<String?>(null) }
    photo?.let { url -> PhotoViewer(url, { photo = null }, { photo = null; onLink(url) }) }
    val reading = LocalReading.current
    val chat = key.kind == PageKind.Qms
    val topic = key.kind == PageKind.Topic
    val quote by rememberUpdatedState(quoteSelection)
    val currentLink by rememberUpdatedState(onLink)
    val ready by rememberUpdatedState(onReady)
    val visiblePost by rememberUpdatedState(onVisiblePost)
    val refresh by rememberUpdatedState(onRefresh)
    var scroll by rememberSaveable(key.url) { mutableIntStateOf(-1) }
    val html = """
        <!doctype html><html lang="ru"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https:; style-src 'unsafe-inline'; form-action 'none'">
        <style>
        :root { color-scheme: ${if (colors.background.luminance() < 0.3f) "dark" else "light"} }
        body { margin: 0 auto; padding: 8px 16px 24px; max-width: 70ch; font: 1rem/1.55 sans-serif;
          background: ${background.css()}; color: $ink; overflow-wrap: anywhere }
        h1 { font-size: 1.38rem; line-height: 1.22; letter-spacing: -.025em; margin: 4px 0 14px }
        h2, h3 { line-height: 1.3; margin: 1.15em 0 .45em }
        a { color: $link }
        img, table { max-width: 100% } img { height: auto } pre { white-space: pre-wrap }
        .editor-preview { white-space: pre-wrap }
        summary { cursor: pointer } :focus-visible { outline: 2px solid $link; outline-offset: 2px }
        details { margin: 6px 0; padding: 6px 8px; border: 1px solid $line; border-radius: 6px }
        blockquote { margin: 6px 0; padding: 4px 8px; background: $surface; border-inline-start: 3px solid $link }
        ${if (topic) """
        body { max-width: 74ch; padding: 2px 0 12px; font-family: system-ui, sans-serif;
          --post-surface: ${colors.surface.toArgb().css()}; --post-header: ${colors.surfaceContainerLow.toArgb().css()};
          --post-line: $line; --post-muted: $muted; --post-quote: $link; --post-down: ${colors.error.toArgb().css()} }
        $TOPIC_POST_STYLES
        .post-signature:not(.show-signature) { display: none }
        """ else ""}
        ${if (chat) """
        body { box-sizing: border-box; min-height: 100vh; padding: 4px 10px 6px; max-width: 60ch; font-size: .94rem;
          display: flex; flex-direction: column; justify-content: flex-end }
        .qms-date { color: $muted; text-align: center; font-size: .75rem; margin: 12px auto 6px; background: $surface; padding: 3px 10px; border-radius: 12px }
        .qms-message { box-sizing: border-box; width: fit-content; max-width: 89%; min-width: min(9ch, 100%);
          align-self: flex-start; flex: none; border-radius: 17px 17px 17px 5px; padding: 8px 13px; margin: 3px 0 4px;
          background: $surface; line-height: 1.43 }
        .qms-message header { display: flex; justify-content: space-between; align-items: baseline;
          gap: 0 12px; flex-wrap: wrap; margin-bottom: 2px; color: $muted; font-size: .72rem }
        .qms-message header small { color: inherit; font-size: inherit; white-space: nowrap }
        .qms-message p { margin: 2px 0 }
        .qms-message.qms-sent { align-self: flex-end; border-radius: 17px 17px 5px 17px;
          background: $accent; color: $accentInk; border-color: transparent }
        .qms-sent header, .qms-sent a { color: $accentInk }
        .qms-sent blockquote, .qms-sent details { background: rgba(0,0,0,.18); color: $accentInk }
        """ else ""}
        .overview { display:flex; gap:12px; align-items:center; margin-bottom:16px }
        .overview > div { flex:1; min-width:0 }
        .overview > a, .overview > img { flex:none; width:clamp(88px,26vw,104px) }
        .overview img { display:block; height:auto; object-fit:contain; max-height:160px }
        .overview > a img { width:100% }
        @media(max-width:360px) {
            .overview { align-items:flex-start }
            .overview .spec { display:block }
            .spec span { display:block }
        }
        .spec { display:grid; grid-template-columns: minmax(0, 2fr) minmax(0, 3fr); gap:8px;
          border-bottom:1px solid $line; padding:6px 0; font-size:.88rem }
        .spec span, .news-comment small, .user-review small { color:$muted }
        .spec b { font-weight:550 }
        .news-comment, .user-review { padding:10px 0; border-top:1px solid $line }
        .news-comment header { font-size:.9rem; margin-bottom:5px }
        .news-comment header small { float:right }
        .news-actions { display:flex; flex-wrap:wrap; align-items:center; gap:16px; font-size:.88rem }
        .news-actions a { display:inline-block; padding:10px 0; font-weight:550; text-decoration:none }
        .comment-reply { margin-left:12px; padding-left:10px; border-left:2px solid $line }
        ${if (!reading.comments) "#comments {display:none}" else ""}
        html { font-size: ${reading.zoom}% }
        body { font-family: ${reading.font.css} }
        ${if (reading.squareAvatars) ".post-portrait {border-radius: 6px}" else ""}
        ${if (!reading.avatars) "a.post-avatar {display:none}" else ""}
        ${if (!reading.images) "img {display:none}" else ""}
        .forum-post > details { margin: 8px; padding: 10px 12px }
        .forum-post > details > summary { color: $link; font-weight: 600 }
        </style></head><body>
        ${if (showTitle) "<h1>${Entities.escape(page.title)}</h1>" else ""}${page.html}
        </body></html>
    """.trimIndent()
    val collapse = topic && reading.collapseFirst && page.target == null && postTarget(key.url) == null
    val document = ReaderDocument(html, followLatest, topicUrl, collapse)
    var generation by remember(key) { mutableIntStateOf(0) }
    var failed by remember(key) { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box(modifier) {
        // WebView keeps painting the previous HTML until the next frame commits.
        // Replace it on palette changes only, keeping the saved scroll offset above.
        androidx.compose.runtime.key(generation, background) {
            var visible by remember(document) { mutableStateOf(false) }
            var slow by remember(document) { mutableStateOf(false) }
            androidx.compose.runtime.LaunchedEffect(document, visible) {
                if (!visible) {
                    kotlinx.coroutines.delay(8000)
                    slow = true
                }
            }
            if (!failed) AndroidView(
                factory = { context ->
                    val web = object : WebView(context) {
                        override fun startActionMode(callback: android.view.ActionMode.Callback, type: Int): android.view.ActionMode? {
                            if (quote == null) return super.startActionMode(callback, type)
                            val quoteId = android.view.View.generateViewId()
                            fun addQuote(mode: android.view.ActionMode, menu: android.view.Menu) {
                                if (menu.findItem(quoteId) != null) return
                                menu.add(0, quoteId, 0, "Цитировать").setOnMenuItemClickListener {
                                    val document = tag
                                    evaluateJavascript("""
                                        (() => {
                                            const s = getSelection();
                                            if (!s || !s.rangeCount || s.isCollapsed) return null;
                                            const parent = s.getRangeAt(0).commonAncestorContainer;
                                            const element = parent.nodeType === 1 ? parent : parent.parentElement;
                                            const post = element?.closest('.post-text')?.closest('.forum-post');
                                            if (!post) return null;
                                            return [post.id.slice(5), s.toString().slice(0, 10000)];
                                        })()
                                    """.trimIndent()) { raw ->
                                        if (tag !== document || !isAttachedToWindow) return@evaluateJavascript
                                        mode.finish()
                                        val pair = runCatching { org.json.JSONArray(raw) }.getOrNull()
                                        val id = pair?.optString(0).orEmpty()
                                        val text = pair?.optString(1).orEmpty()
                                        if ((id.toLongOrNull() ?: 0) > 0 && text.isNotBlank()) quote?.invoke(id, text)
                                        else android.widget.Toast.makeText(context, "Выделите текст одного сообщения", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                    true
                                }.setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM)
                            }
                            // Chromium rebuilds the menu when the selection or smart actions change.
                            return super.startActionMode(object : android.view.ActionMode.Callback2(),
                                android.view.ActionMode.Callback by callback {
                                override fun onPrepareActionMode(mode: android.view.ActionMode, menu: android.view.Menu): Boolean {
                                    callback.onPrepareActionMode(mode, menu)
                                    addQuote(mode, menu)
                                    return true
                                }

                                override fun onGetContentRect(mode: android.view.ActionMode, view: android.view.View, rect: android.graphics.Rect) {
                                    if (callback is android.view.ActionMode.Callback2) callback.onGetContentRect(mode, view, rect)
                                    else super.onGetContentRect(mode, view, rect)
                                }
                            }, type)
                        }

                        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                            val keepLatest = chat && oldh > h && h > 0 && computeVerticalScrollRange() - scrollY <= oldh
                            super.onSizeChanged(w, h, oldw, oldh)
                            if (keepLatest) post { if (tag != null) pageDown(true) }
                        }
                    }.apply {
                        // Only app-owned scroll commands execute. The document CSP blocks scripts.
                        settings.javaScriptEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    SwipeRefreshLayout(context).apply {
                        addView(web)
                        tag = web
                        setOnRefreshListener { refresh?.invoke() }
                    }
                },
                modifier = Modifier.fillMaxSize().semantics {
                    if (onRefresh != null) customActions = listOf(CustomAccessibilityAction("Обновить") {
                        onRefresh()
                        true
                    })
                },
                onRelease = { container ->
                    val web = container.tag as? WebView ?: return@AndroidView
                    web.tag = null
                    web.setOnScrollChangeListener(null)
                    ready(null)
                    container.removeView(web)
                    web.destroy()
                },
                update = { container ->
                    container.isEnabled = onRefresh != null
                    container.setColorSchemeColors(colors.primary.toArgb())
                    container.setProgressBackgroundColorSchemeColor(colors.surfaceContainerHigh.toArgb())
                    container.isRefreshing = refreshing
                    val view = container.tag as WebView
                    view.keepScreenOn = reading.keepAwake
                    val previous = view.tag as? ReaderDocument
                    if (previous != document) {
                        val offset = scroll
                        val bottom = chat && (offset < 0 || (previous != null &&
                            (followLatest != previous.followLatest || !view.canScrollVertically(1))))
                        val target = (page.target ?: postTarget(key.url))?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                        view.tag = document
                        view.setBackgroundColor(background)
                        view.setOnScrollChangeListener(null)
                        view.settings.blockNetworkImage = !reading.images
                        view.webViewClient = object : WebViewClient() {
                            @androidx.annotation.RequiresApi(26)
                            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                                if (container.tag === view) {
                                    container.tag = null
                                    view.tag = null
                                    container.removeView(view)
                                    ready(null)
                                    view.destroy()
                                    failed = true
                                }
                                return true
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                                    override fun onComplete(requestId: Long) {
                                        if (view.tag !== document) return
                                        view.evaluateJavascript("""
                                            if (${document.collapseFirst}) {
                                                const first = document.querySelector('.forum-post');
                                                const text = first?.querySelector(':scope > .post-text');
                                                if (text && first.querySelector('.post-byline span')?.textContent.trim() === '#1') {
                                                    const fold = document.createElement('details');
                                                    const label = document.createElement('summary');
                                                    label.textContent = 'Первое сообщение';
                                                    text.replaceWith(fold);
                                                    fold.append(label, text);
                                                }
                                            }
                                            for (const img of document.images) {
                                                if (img.closest('a,summary') || !img.src.startsWith('https://')) continue;
                                                const link = document.createElement('a');
                                                link.href = img.src;
                                                link.setAttribute('aria-label', img.alt || 'Открыть изображение');
                                                img.replaceWith(link);
                                                link.appendChild(img);
                                            }
                                        """.trimIndent(), null)
                                        var scrolledAt = 0L
                                        var savedPost = target
                                        val location = document.topicUrl
                                        val rememberPost = Runnable {
                                            if (location != null && view.tag === document) {
                                                val time = scrolledAt
                                                view.evaluateJavascript(VISIBLE_TOPIC_POST) { result ->
                                                    val post = result.orEmpty().removeSurrounding("\"")
                                                    if (view.tag === document && post != savedPost && topicPostId.matches(post)) {
                                                        savedPost = post
                                                        visiblePost(location, post, time)
                                                    }
                                                }
                                            }
                                        }
                                        fun trackScroll(y: Int) {
                                            scroll = y
                                            if (location != null) {
                                                scrolledAt = System.currentTimeMillis()
                                                view.removeCallbacks(rememberPost)
                                                view.postDelayed(rememberPost, 250)
                                            }
                                        }
                                        view.setOnScrollChangeListener { _, _, y, _, oldY ->
                                            if (y != oldY) trackScroll(y)
                                        }
                                        // The reader can already be scrolled before the first visual callback.
                                        if (location != null && target == null && offset < 0 && view.scrollY > 0) {
                                            trackScroll(view.scrollY)
                                        }
                                        // Android WebView can report zero for viewport units inside a Compose-weighted view.
                                        if (chat) view.evaluateJavascript(
                                            "window.onresize = () => { document.body.style.minHeight = window.innerHeight + 'px'; }; window.onresize();",
                                            null,
                                        )
                                        when {
                                            bottom -> view.evaluateJavascript("window.scrollTo(0, document.body.scrollHeight)", null)
                                            offset >= 0 -> view.scrollTo(0, offset)
                                            target != null -> view.evaluateJavascript("document.getElementById('entry$target')?.scrollIntoView()", null)
                                        }
                                        visible = true
                                        ready(view)
                                    }
                                })
                            }

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame) return true
                                val link = request.url.toString()
                                if (previewableImage(link)) photo = link else currentLink(link)
                                return true
                            }
                        }
                        view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", key.url)
                    }
                },
            )
            if (failed || !visible) {
                if (failed || slow) {
                    androidx.compose.material3.TextButton(
                        onClick = { failed = false; generation++ },
                        modifier = Modifier.align(androidx.compose.ui.Alignment.Center),
                    ) {
                        androidx.compose.material3.Text(if (failed) "Страница не отобразилась · Повторить" else "Открыть текст заново")
                    }
                } else androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}

private fun Int.css(): String = "#" + (this and 0xFFFFFF).toString(16).padStart(6, '0')
