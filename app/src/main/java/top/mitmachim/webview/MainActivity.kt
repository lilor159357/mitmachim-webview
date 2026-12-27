package top.mitmachim.webview

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.util.Log
import java.util.Locale
import android.view.View
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var errorOverlay: View
    private lateinit var fullscreenContainer: FrameLayout

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var lastAllowedUrl: String = UrlPolicy.HOME_URL
    private var mainFrameErrorOccurred: Boolean = false

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        callback.onReceiveValue(uris)
        filePathCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isNight
            isAppearanceLightNavigationBars = !isNight
        }

        rootContainer = findViewById(R.id.rootContainer)
        swipeRefresh = findViewById(R.id.swipeRefresh)
        webView = findViewById(R.id.webView)
        progressBar = findViewById(R.id.progressBar)
        errorOverlay = findViewById(R.id.errorOverlay)
        fullscreenContainer = findViewById(R.id.fullscreenContainer)

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { view, insets ->
            val barsAndIme = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            view.setPadding(barsAndIme.left, barsAndIme.top, barsAndIme.right, barsAndIme.bottom)
            insets
        }

        findViewById<Button>(R.id.retryButton).setOnClickListener {
            hideError()
            webView.reload()
        }
        findViewById<Button>(R.id.homeButton).setOnClickListener {
            hideError()
            webView.loadUrl(UrlPolicy.HOME_URL)
        }

        swipeRefresh.setColorSchemeResources(R.color.brand_primary)
        swipeRefresh.setOnRefreshListener {
            hideError()
            webView.reload()
        }

        configureWebView()
        setupBackNavigation()

        if (savedInstanceState != null) {
            val restored = webView.restoreState(savedInstanceState)
            if (restored == null) {
                loadInitialUrl(intent)
            }
        } else {
            loadInitialUrl(intent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val deepLink = extractAllowedDeepLink(intent)
        if (deepLink != null) {
            Log.i(TAG, "DEEP_LINK_ALLOWED url=$deepLink")
            hideError()
            webView.loadUrl(deepLink)
        } else if (intent.dataString != null) {
            Log.i(TAG, "DEEP_LINK_BLOCKED_OR_EXTERNAL")
            ExternalLinkHandler.openOrBlock(this, intent.dataString!!)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, false)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = true
        }

        webView.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            swipeRefresh.isEnabled = (scrollY == 0 && customView == null)
        }

        webView.webViewClient = MitmachimWebViewClient()
        webView.webChromeClient = MitmachimWebChromeClient()

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (!UrlPolicy.isAllowedUrl(url)) {
                ExternalLinkHandler.openOrBlock(this, url)
                return@setDownloadListener
            }
            startInternalDownload(url, userAgent, contentDisposition, mimeType)
        }
    }

    private fun startInternalDownload(
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String
    ) {
        try {
            val safeUrl = UrlPolicy.upgradeToHttpsIfInternal(url)
            val fileName = URLUtil.guessFileName(safeUrl, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(safeUrl)).apply {
                setMimeType(mimeType)
                addRequestHeader("User-Agent", userAgent)
                val cookies = CookieManager.getInstance().getCookie(safeUrl)
                if (!cookies.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookies)
                }
                setTitle(fileName)
                setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(this, R.string.download_started, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Log.w(TAG, "DOWNLOAD_FAILED: ${e.javaClass.simpleName}")
            Toast.makeText(this, R.string.download_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadInitialUrl(intent: Intent?) {
        val deepLink = extractAllowedDeepLink(intent)
        val rawData = intent?.dataString
        if (deepLink != null) {
            Log.i(TAG, "LOAD_START deep_link")
            webView.loadUrl(deepLink)
        } else {
            if (!rawData.isNullOrBlank() && !UrlPolicy.isAllowedUrl(rawData)) {
                Log.i(TAG, "DEEP_LINK_BLOCKED_OR_EXTERNAL on cold start")
                ExternalLinkHandler.openOrBlock(this, rawData)
            }
            Log.i(TAG, "LOAD_START home")
            webView.loadUrl(UrlPolicy.HOME_URL)
        }
    }

    private fun extractAllowedDeepLink(intent: Intent?): String? {
        val data = intent?.dataString ?: return null
        return if (UrlPolicy.isAllowedUrl(data)) {
            UrlPolicy.upgradeToHttpsIfInternal(data)
        } else {
            null
        }
    }

    private fun handleNavigation(url: String?, isMainFrame: Boolean): Boolean {
        return when (UrlPolicy.decideNavigation(url, isMainFrame)) {
            UrlPolicy.LinkDecision.ALLOW_INTERNAL -> {
                if (url != null && url.lowercase(Locale.ROOT).startsWith("http://") && UrlPolicy.isAllowedUrl(url)) {
                    val upgraded = UrlPolicy.upgradeToHttpsIfInternal(url)
                    webView.loadUrl(upgraded)
                    true
                } else {
                    false
                }
            }
            UrlPolicy.LinkDecision.OPEN_EXTERNAL_OR_BLOCK -> {
                ExternalLinkHandler.openOrBlock(this, url!!)
                true
            }
            UrlPolicy.LinkDecision.BLOCK_WITH_NOTICE -> {
                Log.i(TAG, "BLOCK_SCHEME scheme=${UrlPolicy.extractScheme(url)}")
                Toast.makeText(this, R.string.blocked_link_notice, Toast.LENGTH_SHORT).show()
                true
            }
            UrlPolicy.LinkDecision.BLOCK_SILENTLY -> {
                true
            }
        }
    }

    private fun showError() {
        errorOverlay.visibility = View.VISIBLE
        swipeRefresh.isRefreshing = false
        progressBar.visibility = View.GONE
    }

    private fun hideError() {
        mainFrameErrorOccurred = false
        errorOverlay.visibility = View.GONE
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customView != null) {
                    hideCustomView()
                } else if (webView.canGoBack()) {
                    hideError()
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun hideCustomView() {
        val view = customView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        swipeRefresh.visibility = View.VISIBLE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
        webView.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    private inner class MitmachimWebViewClient : WebViewClient() {

        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest
        ): Boolean {
            return handleNavigation(request.url?.toString(), request.isForMainFrame)
        }

        @Deprecated("Deprecated in Java")
        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
            return handleNavigation(url, isMainFrame = true)
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            if (url.isNullOrBlank() || url.equals("about:blank", ignoreCase = true)) return

            // Defense-in-depth if a redirect ever slips past shouldOverrideUrlLoading
            if (!UrlPolicy.isAllowedUrl(url)) {
                Log.w(TAG, "GUARD_STOPPED_EXTERNAL_PAGE")
                view.stopLoading()
                handleNavigation(url, isMainFrame = true)
                view.loadUrl(lastAllowedUrl)
                return
            }

            mainFrameErrorOccurred = false
            lastAllowedUrl = UrlPolicy.upgradeToHttpsIfInternal(url)
            progressBar.visibility = View.VISIBLE
        }

        override fun onPageFinished(view: WebView, url: String?) {
            super.onPageFinished(view, url)
            swipeRefresh.isRefreshing = false
            progressBar.visibility = View.GONE
            CookieManager.getInstance().flush()
            if (!mainFrameErrorOccurred && url != null && UrlPolicy.isAllowedUrl(url)) {
                errorOverlay.visibility = View.GONE
                Log.i(TAG, "PAGE_FINISHED title=${view.title}")
            }
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError
        ) {
            super.onReceivedError(view, request, error)
            if (request.isForMainFrame) {
                Log.w(TAG, "ERROR_MAIN code=${error.errorCode}")
                mainFrameErrorOccurred = true
                showError()
            }
        }

        override fun onReceivedSslError(
            view: WebView,
            handler: SslErrorHandler,
            error: SslError
        ) {
            Log.w(TAG, "SSL_ERROR_BLOCKED")
            handler.cancel()
            Toast.makeText(
                this@MainActivity,
                R.string.ssl_error_blocked,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private inner class MitmachimWebChromeClient : WebChromeClient() {

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progressBar.progress = newProgress
            progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
        }

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean {
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false

            // Fast path when the anchor href is immediately available
            val hitResult = view.hitTestResult
            val hitUrl = hitResult.extra
            if (!hitUrl.isNullOrBlank() &&
                (hitResult.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                    hitResult.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)
            ) {
                if (UrlPolicy.isAllowedUrl(hitUrl)) {
                    view.loadUrl(UrlPolicy.upgradeToHttpsIfInternal(hitUrl))
                } else {
                    handleNavigation(hitUrl, isMainFrame = true)
                }
                return false
            }

            // General path for window.open() / JS-created popups
            val tempWebView = WebView(this@MainActivity)
            tempWebView.settings.javaScriptEnabled = false
            tempWebView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    popupView: WebView,
                    request: WebResourceRequest
                ): Boolean {
                    val targetUrl = request.url?.toString()
                    if (UrlPolicy.isAllowedUrl(targetUrl)) {
                        webView.loadUrl(UrlPolicy.upgradeToHttpsIfInternal(targetUrl!!))
                    } else {
                        handleNavigation(targetUrl, isMainFrame = true)
                    }
                    popupView.post { popupView.destroy() }
                    return true
                }

                override fun onPageStarted(popupView: WebView, url: String?, favicon: Bitmap?) {
                    if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                        popupView.stopLoading()
                        if (UrlPolicy.isAllowedUrl(url)) {
                            webView.loadUrl(UrlPolicy.upgradeToHttpsIfInternal(url))
                        } else {
                            handleNavigation(url, isMainFrame = true)
                        }
                        popupView.post { popupView.destroy() }
                    }
                }
            }
            transport.webView = tempWebView
            resultMsg.sendToTarget()
            return true
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams
        ): Boolean {
            this@MainActivity.filePathCallback?.onReceiveValue(null)
            this@MainActivity.filePathCallback = filePathCallback
            return try {
                val intent = fileChooserParams.createIntent()
                fileChooserLauncher.launch(intent)
                true
            } catch (e: Exception) {
                this@MainActivity.filePathCallback = null
                false
            }
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customView != null) {
                callback.onCustomViewHidden()
                return
            }
            customView = view
            customViewCallback = callback
            swipeRefresh.visibility = View.GONE
            fullscreenContainer.addView(view)
            fullscreenContainer.visibility = View.VISIBLE
            swipeRefresh.isEnabled = false
        }

        override fun onHideCustomView() {
            hideCustomView()
        }
    }

    companion object {
        private const val TAG = "MitmachimWebView"
    }
}
