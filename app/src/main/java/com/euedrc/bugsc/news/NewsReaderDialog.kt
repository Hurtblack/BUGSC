package com.euedrc.bugsc.news

import com.euedrc.bugsc.ui.AndroidHudTheme
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.AtomicFile
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.util.writeBytes
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.euedrc.bugsc.ImageLoader
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.ui.ImagePreviewDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

class NewsReaderSelection : ViewModel() {
    var article: NewsItem? = null
}

class NewsReaderDialog : DialogFragment() {
    private var selected: NewsItem? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_TITLE, android.R.style.Theme_Material_NoActionBar)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val selection = ViewModelProvider(this)[NewsReaderSelection::class.java]
        selected?.let { selection.article = it }
        val args = requireArguments()
        val file = AtomicFile(File(requireContext().cacheDir, "news-reader-" + args.getString("snapshot")))
        val title = args.getString("title").orEmpty()
        val link = args.getString("link").orEmpty()
        return ComposeView(requireContext()).apply {
            id = android.R.id.content
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                var doc by remember { mutableStateOf<NewsContentDocument?>(null) }
                var error by remember { mutableStateOf<String?>(null) }
                var attempt by remember { mutableIntStateOf(0) }
                var article by remember { mutableStateOf(selection.article) }
                var linkFailed by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    // Keep potentially large source HTML out of saved-instance-state parcels.
                    val snapshot = selection.article ?: return@LaunchedEffect
                    withContext(Dispatchers.IO) {
                        if (!file.baseFile.exists()) {
                            try {
                                file.writeBytes(NewsCacheCodec.encode(listOf(snapshot), 0).toByteArray())
                            } catch (_: IOException) {
                                // The retained selection still supports reading if the cache is full.
                            }
                        }
                    }
                }
                LaunchedEffect(attempt) {
                    error = null
                    try {
                        val item = selection.article ?: withContext(Dispatchers.IO) {
                            NewsCacheCodec.decode(file.readFully().decodeToString())?.items?.singleOrNull()
                        } ?: throw IOException()
                        article = item
                        selection.article = item
                        doc = NewsContentProjector.project(item)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: NewsContentLimitException) {
                        error = "来源内容超过阅读限制，可打开原文"
                    } catch (_: Exception) {
                        error = "资讯内容读取失败"
                    }
                }
                AndroidHudTheme {
                    val colors = MaterialTheme.colorScheme
                    Column(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().padding(horizontal = 16.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { dismiss() }) { Text("返回资讯列表") }
                            OutlinedButton(onClick = { linkFailed = !openOriginal(link) }) { Text("打开原文") }
                        }
                        if (linkFailed) Text("无法打开资讯链接，请重试", color = colors.error)
                        ReaderContent(article, title, doc, error, onRetry = { attempt++ })
                    }
                }
            }
        }
    }

    @Composable
    private fun ReaderContent(
        article: NewsItem?,
        title: String,
        body: NewsContentDocument?,
        error: String?,
        onRetry: () -> Unit,
    ) {
        val colors = MaterialTheme.colorScheme
        val images = remember(body) { body?.blocks?.filterIsInstance<NewsContentBlock.Image>().orEmpty() }
        val imageUrls = remember(images) { images.map { it.url } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(article?.title ?: title, Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall, color = colors.onBackground)
            }
            val byline = article?.let(::newsByline).orEmpty()
            if (byline.isNotEmpty()) item {
                Text(byline, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            val note = when (body?.kind) {
                NewsContentKind.SUMMARY -> "来源摘要"
                NewsContentKind.EMPTY -> "暂无可展示正文"
                null -> error ?: "正在读取资讯内容"
                else -> null
            }
            if (note != null) item { Text(note, color = colors.onSurfaceVariant) }
            if (error != null) item { TextButton(onClick = onRetry) { Text("重试") } }
            if (body?.omittedEmbeddedContent == true) item {
                Text("已省略来源中的嵌入内容", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            items(body?.blocks.orEmpty(), key = { it.key }) { block ->
                when (block) {
                    is NewsContentBlock.Text -> Text(block.text, color = colors.onBackground, style = MaterialTheme.typography.bodyLarge)
                    is NewsContentBlock.Heading -> Text(block.text, Modifier.semantics { heading() },
                        color = colors.onBackground, style = MaterialTheme.typography.titleLarge)
                    is NewsContentBlock.Image -> AndroidView(
                        modifier = Modifier.fillMaxWidth().height(180.dp).clickable {
                            ImagePreviewDialog.show(this@NewsReaderDialog, imageUrls, images.indexOf(block))
                        },
                        factory = { context -> ImageView(context).apply {
                            contentDescription = block.alt.ifBlank { "正文配图" }
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            ImageLoader.load(this@NewsReaderDialog, this, block.url,
                                requestedWidth = resources.displayMetrics.widthPixels,
                                requestedHeight = (180 * resources.displayMetrics.density).toInt())
                        } },
                    )
                }
            }
        }
    }

    private fun openOriginal(link: String): Boolean {
        val uri = Uri.parse(link)
        if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrBlank()) return false
        return try {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("news", "open_link")
            startActivity(Intent(Intent.ACTION_VIEW, uri))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    override fun onDestroy() {
        if (isRemoving) {
            val snapshot = requireArguments().getString("snapshot")
            AtomicFile(File(requireContext().cacheDir, "news-reader-" + snapshot)).delete()
        }
        super.onDestroy()
    }

    companion object {
        fun show(parent: Fragment, item: NewsItem) {
            val manager = parent.childFragmentManager
            if (manager.isStateSaved || manager.findFragmentByTag("news-reader") != null) return
            NewsReaderDialog().apply {
                selected = item
                arguments = Bundle().apply {
                    putString("snapshot", UUID.randomUUID().toString())
                    putString("title", item.title)
                    putString("link", item.link)
                }
            }.showNow(manager, "news-reader")
        }
    }
}
