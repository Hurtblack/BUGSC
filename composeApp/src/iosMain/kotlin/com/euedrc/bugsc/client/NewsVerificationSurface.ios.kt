@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.euedrc.bugsc.client

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ObjCSignatureOverride
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorCancelled
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLRequest
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.setAccessibilityElements
import platform.UIKit.setIsAccessibilityElement
import platform.WebKit.*
import platform.darwin.NSObject

@Composable
internal actual fun PlatformNewsVerificationSurface(
    owner: NewsVerificationOwner,
    attempt: NewsVerificationOwner.Attempt,
    modifier: Modifier,
) {
    UIKitView(
        factory = {
            UIView().also { container ->
                val surface = owner.acquireSurface(attempt) {
                    val port = IosSessionHooks.newsVerificationPortForAcceptance
                    val policy = when {
                        port == null -> NewsVerificationPolicy.production()
                        port in 1..65535 -> NewsVerificationPolicy.loopbackForAcceptance(port)
                        else -> null
                    }
                    if (policy == null) {
                        owner.updateStatus(attempt, NewsVerificationStatus.Failed)
                        NewsVerificationSurface {}
                    } else IosNewsVerificationSurface(owner, attempt, policy)
                }
                (surface as? IosNewsVerificationSurface)?.attach(container)
            }
        },
        modifier = modifier,
        update = { container ->
            // Compose 1.8.2 marks its interactive UIKit wrapper as an accessibility element.
            // Expose its native descendants so WebKit can provide the actual document controls.
            container.superview?.setIsAccessibilityElement(false)
        },
        onRelease = { container ->
            // A later mount can already own the same web view.
            container.setAccessibilityElements(null)
            for (child in container.subviews.filterIsInstance<WKWebView>()) {
                if (child.superview === container) child.removeFromSuperview()
            }
        },
        onReset = null,
        properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true),
    )
}

private class IosNewsVerificationSurface(
    owner: NewsVerificationOwner,
    attempt: NewsVerificationOwner.Attempt,
    policy: NewsVerificationPolicy,
) : NewsVerificationSurface {
    // Both WebKit delegate properties are weak.
    private var delegate: VerificationNavigationDelegate? = VerificationNavigationDelegate(owner, attempt, policy)
    private var browser: WKWebView? = null

    init {
        val configuration = WKWebViewConfiguration().apply {
            websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
        }
        val web = WKWebView(CGRectMake(0.0, 0.0, 0.0, 0.0), configuration)
        browser = web
        web.navigationDelegate = delegate
        web.UIDelegate = delegate
        web.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        val url = requireNotNull(NSURL.URLWithString(policy.initialUrl))
        if (web.loadRequest(NSURLRequest.requestWithURL(url)) == null) {
            owner.updateStatus(attempt, NewsVerificationStatus.Failed)
        }
    }

    fun attach(container: UIView) {
        val web = browser ?: return
        web.superview?.setAccessibilityElements(null)
        container.addSubview(web)
        web.setFrame(container.bounds)
        container.setIsAccessibilityElement(false)
        container.setAccessibilityElements(listOf(web))
    }

    override fun close() {
        val web = browser ?: return
        delegate?.released = true
        browser = null
        web.navigationDelegate = null
        web.UIDelegate = null
        delegate = null
        web.stopLoading()
        web.superview?.setAccessibilityElements(null)
        web.removeFromSuperview()
    }
}

private class VerificationNavigationDelegate(
    private val owner: NewsVerificationOwner,
    private val attempt: NewsVerificationOwner.Attempt,
    private val policy: NewsVerificationPolicy,
) : NSObject(), WKNavigationDelegateProtocol, WKUIDelegateProtocol {
    var released = false
    private val active get() = !released && owner.isCurrent(attempt)
    private val loads = NewsVerificationNavigation<WKNavigation>(
        publish = { value -> if (active) owner.updateStatus(attempt, value) },
        sameNavigation = { first, second -> first.isEqual(second) },
    )

    private fun allowsFrame(url: NSURL?, main: Boolean): Boolean {
        val raw = url?.absoluteString ?: return false
        if (main) return policy.allowsTopLevel(raw)
        return when (url.scheme?.lowercase()) {
            "https", "http" -> true
            "about" -> raw == "about:blank" || raw == "about:srcdoc"
            else -> false
        }
    }

    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationAction: WKNavigationAction,
        decisionHandler: (WKNavigationActionPolicy) -> Unit,
    ) {
        val action = decidePolicyForNavigationAction
        val frame = action.targetFrame
        val allow = active && frame != null && !action.shouldPerformDownload && allowsFrame(action.request.URL, frame.mainFrame)
        loads.decided(allow)
        decisionHandler(if (allow) WKNavigationActionPolicy.WKNavigationActionPolicyAllow else WKNavigationActionPolicy.WKNavigationActionPolicyCancel)
    }

    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationResponse: WKNavigationResponse,
        decisionHandler: (WKNavigationResponsePolicy) -> Unit,
    ) {
        val navigation = decidePolicyForNavigationResponse
        val response = navigation.response
        val disposition = (response as? NSHTTPURLResponse)?.valueForHTTPHeaderField("Content-Disposition")
        val attachment = disposition?.substringBefore(';')?.trim().equals("attachment", ignoreCase = true)
        val allow = active && navigation.canShowMIMEType && !attachment && allowsFrame(response.URL, navigation.forMainFrame)
        loads.decided(allow)
        decisionHandler(if (allow) WKNavigationResponsePolicy.WKNavigationResponsePolicyAllow else WKNavigationResponsePolicy.WKNavigationResponsePolicyCancel)
    }

    override fun webView(
        webView: WKWebView,
        createWebViewWithConfiguration: WKWebViewConfiguration,
        forNavigationAction: WKNavigationAction,
        windowFeatures: WKWindowFeatures,
    ): WKWebView? {
        loads.decided(allow = false)
        return null
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didStartProvisionalNavigation: WKNavigation?) {
        reportNavigation("start", didStartProvisionalNavigation)
        loads.started(didStartProvisionalNavigation)
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) {
        reportNavigation("finish", didFinishNavigation)
        loads.finished(didFinishNavigation)
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didFailNavigation: WKNavigation?, withError: NSError) {
        reportNavigation("fail", didFailNavigation)
        loads.failed(didFailNavigation, withError.isPolicyCancellation())
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, didFailProvisionalNavigation: WKNavigation?, withError: NSError) {
        reportNavigation("provisionalFail", didFailProvisionalNavigation)
        loads.failed(didFailProvisionalNavigation, withError.isPolicyCancellation())
    }

    private fun reportNavigation(stage: String, received: WKNavigation?) {
        val report = IosSessionHooks.newsVerificationNavigationForAcceptance ?: return
        val expected = loads.current
        val wrapper: Any? = received
        val previousWrapper: Any? = expected
        report(stage, received != null, wrapper != null && wrapper === previousWrapper,
            received != null && expected?.isEqual(received) == true)
    }

    // WebKit can report either cancellation or "frame load interrupted by policy change" after a denial.
    private fun NSError.isPolicyCancellation() =
        (domain == NSURLErrorDomain && code == NSURLErrorCancelled) || (domain == "WebKitErrorDomain" && code == 102L)

    override fun webViewWebContentProcessDidTerminate(webView: WKWebView) = loads.terminated()
}
