package com.dailyworks.apnalaundry.ui.screens.leads

import com.dailyworks.apnalaundry.core.Platform
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKUIDelegateProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWindowFeatures
import platform.darwin.NSObject

/**
 * Razorpay web Checkout in a full-screen WKWebView. UPI app links (upi://, phonepe://, tez://…)
 * open the app; popups (card 3-D Secure, net banking) open as web views on top, so checkout.js's
 * window.opener messaging still works. The result comes once: handler → Success, closed → Failure(0).
 */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class, ExperimentalForeignApi::class)
@kotlin.native.HiddenFromObjC
actual object LeadCheckout {
    actual val available: Boolean = true

    /** The session on screen (keeps its delegates alive; WKWebView holds them weakly). */
    private var session: Session? = null

    actual fun launchOrder(keyId: String, orderId: String, amountPaise: Int, description: String, contact: String?, onResult: (LeadCheckoutResult) -> Unit) {
        val top = topController() ?: return onResult(LeadCheckoutResult.Failure(2, "no window"))
        session?.finish(null)
        val s = Session(onResult)
        session = s
        s.present(top, razorpayCheckoutHtml(keyId, orderId, amountPaise, description, contact))
    }

    @Serializable
    private data class Msg(val ok: Boolean = false, val code: Int = 0, val description: String? = null,
                           val paymentId: String? = null, val orderId: String? = null, val signature: String? = null)

    private val json = Json { ignoreUnknownKeys = true }

    private class Session(private var onResult: ((LeadCheckoutResult) -> Unit)?) {
        private val controller = UIViewController(nibName = null, bundle = null)
        private val content = WKUserContentController()
        private val handler = MessageHandler(this)
        private val nav = NavDelegate()
        private val ui = UiDelegate(nav)
        private lateinit var web: WKWebView

        fun present(top: UIViewController, html: String) {
            content.addScriptMessageHandler(handler, name = "rzp")
            val config = WKWebViewConfiguration()
            config.userContentController = content
            config.preferences.javaScriptCanOpenWindowsAutomatically = true
            web = WKWebView(frame = top.view.bounds, configuration = config)
            web.navigationDelegate = nav
            web.UIDelegate = ui
            web.opaque = false
            web.backgroundColor = UIColor.whiteColor
            controller.view = web
            controller.modalPresentationStyle = UIModalPresentationFullScreen
            top.presentViewController(controller, animated = true, completion = null)
            // A real https origin (our API host) for checkout.js; the page itself is local.
            web.loadHTMLString(html, baseURL = NSURL.URLWithString("https://shwetamakeover.online/"))
        }

        fun onMessage(body: String) {
            val m = runCatching { json.decodeFromString(Msg.serializer(), body) }.getOrNull() ?: return
            finish(if (m.ok) LeadCheckoutResult.Success(m.paymentId, m.orderId, m.signature) else LeadCheckoutResult.Failure(m.code, m.description))
        }

        /** Closes the web view and reports [result] (null: replaced by a newer checkout, reported as closed). */
        fun finish(result: LeadCheckoutResult?) {
            val cb = onResult ?: return
            onResult = null
            content.removeScriptMessageHandlerForName("rzp")
            controller.dismissViewControllerAnimated(true, completion = null)
            if (session === this) session = null
            cb(result ?: LeadCheckoutResult.Failure(0))
        }
    }

    private class MessageHandler(private val session: Session) : NSObject(), WKScriptMessageHandlerProtocol {
        override fun userContentController(userContentController: WKUserContentController, didReceiveScriptMessage: WKScriptMessage) {
            (didReceiveScriptMessage.body as? String)?.let(session::onMessage)
        }
    }

    /** UPI / bank-app links leave the web view for the app; everything web stays. */
    private class NavDelegate : NSObject(), WKNavigationDelegateProtocol {
        override fun webView(webView: WKWebView, decidePolicyForNavigationAction: WKNavigationAction, decisionHandler: (WKNavigationActionPolicy) -> Unit) {
            val url = decidePolicyForNavigationAction.request.URL
            val scheme = url?.scheme?.lowercase()
            if (url != null && scheme != null && scheme !in WEB_SCHEMES) {
                url.absoluteString?.let { Platform.openUrl(it) }
                decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyCancel)
                return
            }
            decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyAllow)
        }
    }

    /** window.open (3-D Secure, net banking): a web view on top; window.close removes it. */
    private class UiDelegate(private val nav: NavDelegate) : NSObject(), WKUIDelegateProtocol {
        override fun webView(
            webView: WKWebView, createWebViewWithConfiguration: WKWebViewConfiguration,
            forNavigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures,
        ): WKWebView? {
            val popup = WKWebView(frame = webView.bounds, configuration = createWebViewWithConfiguration)
            popup.navigationDelegate = nav
            popup.UIDelegate = this
            webView.addSubview(popup)
            return popup
        }

        override fun webViewDidClose(webView: WKWebView) {
            webView.removeFromSuperview()
        }
    }

    private val WEB_SCHEMES = setOf("http", "https", "about", "data", "blob", "javascript")

    private fun topController(): UIViewController? {
        val window = UIApplication.sharedApplication.connectedScenes
            .filterIsInstance<UIWindowScene>()
            .flatMap { it.windows.filterIsInstance<UIWindow>() }
            .firstOrNull { it.isKeyWindow() }
        var top = window?.rootViewController
        while (top?.presentedViewController != null) top = top.presentedViewController
        return top
    }
}
