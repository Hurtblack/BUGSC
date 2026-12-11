package com.euedrc.bugsc.client

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private val defaultCatalogImages = CatalogImageLoader()

private data class CatalogImageRequest(
    val urls: List<String>,
    val description: String,
    val maxEdge: Int,
    val loader: CatalogImageLoader,
)

/** The caller owns a fixed display size; failure/retry never removes its geometry. */
@Composable
internal fun CatalogImage(
    urls: List<String>,
    description: String,
    modifier: Modifier = Modifier,
    maxEdge: Int = 384,
    loader: CatalogImageLoader = defaultCatalogImages,
    compactRetry: Boolean = false,
    contentScale: ContentScale = ContentScale.Fit,
) {
    val request = remember(urls, description, maxEdge, loader) {
        CatalogImageRequest(urls.filter(String::isNotBlank).distinct(), description, maxEdge, loader)
    }
    var attempt by remember(request) { mutableStateOf(0) }
    var bitmap by remember(request) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(request) { mutableStateOf(false) }
    var failed by remember(request) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(request to attempt) {
        bitmap = null
        failed = false
        loading = request.urls.isNotEmpty()
        val work = scope.launch {
            if (request.urls.isNotEmpty()) {
                val image = request.loader.load(request.urls, request.maxEdge)
                currentCoroutineContext().ensureActive()
                bitmap = image
                failed = image == null
                loading = false
            }
        }
        onPauseOrDispose {
            // Cancellation happens at the lifecycle boundary, without waiting for a new frame.
            work.cancel()
            bitmap = null
            loading = false
            failed = false
        }
    }
    Box(modifier.background(Color(0xFF09131D)), contentAlignment = Alignment.Center) {
        val image = bitmap
        when {
            image != null -> Image(image, description, Modifier.fillMaxSize(), contentScale = contentScale)
            loading -> Text("图片加载中", Modifier.semantics { contentDescription = "$description，图片加载中" }, style = MaterialTheme.typography.labelSmall)
            failed && compactRetry -> TextButton(
                onClick = { attempt++ },
                modifier = Modifier.fillMaxSize().semantics {
                    contentDescription = "$description，重试图片，图片加载失败"
                },
                contentPadding = PaddingValues(0.dp),
            ) { Text("加载失败 · 重试", style = MaterialTheme.typography.labelSmall) }
            failed -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("图片加载失败", Modifier.semantics { contentDescription = "$description，图片加载失败" }, style = MaterialTheme.typography.labelSmall)
                TextButton(
                    onClick = { attempt++ },
                    modifier = Modifier.semantics { contentDescription = "$description，重试图片" },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) { Text("重试图片", style = MaterialTheme.typography.labelSmall) }
            }
            else -> Text("暂无图片", Modifier.semantics { contentDescription = "$description，暂无图片" }, style = MaterialTheme.typography.labelSmall)
        }
    }
}
