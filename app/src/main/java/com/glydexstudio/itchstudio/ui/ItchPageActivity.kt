package com.glydexstudio.itchstudio.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.glydexstudio.itchstudio.R
import com.glydexstudio.itchstudio.databinding.ActivityItchPageBinding
import com.glydexstudio.itchstudio.net.ItchWeb

/**
 * Opens an itch.io page inside the app, signed in with the same browser session as the Account
 * tab, in a desktop layout by default. The page's own controls, such as Edit Theme and Save,
 * do the editing. This screen adds no JavaScript bridge and does not read the page's content.
 * Links that leave itch.io open in the phone's browser.
 */
class ItchPageActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_HINT = "hint"
        private const val EXTRA_THEME_EDITOR = "theme_editor_enabled"
        private const val STATE_DESKTOP = "desktop_layout"

        fun createIntent(
            context: Context,
            url: String,
            title: String,
            hint: String,
            themeEditorEnabled: Boolean = true
        ): Intent =
            Intent(context, ItchPageActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_HINT, hint)
                .putExtra(EXTRA_THEME_EDITOR, themeEditorEnabled)
    }

    private lateinit var binding: ActivityItchPageBinding
    private var desktopLayout = true
    private var themeEditorEnabled = true
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null

    /** Lets the page's file inputs (for example cover images) pick files from the phone. */
    private val filePicker = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        pendingFileCallback?.onReceiveValue(uris.toTypedArray())
        pendingFileCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityItchPageBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = intent.getStringExtra(EXTRA_TITLE) ?: "itch.io"
        binding.hintText.text = intent.getStringExtra(EXTRA_HINT).orEmpty()
        themeEditorEnabled = intent.getBooleanExtra(EXTRA_THEME_EDITOR, true)
        binding.themeEditorButton.visibility = if (themeEditorEnabled) View.VISIBLE else View.GONE
        binding.themeEditorButton.setOnClickListener { openThemeEditorControl() }
        binding.themeEditorButton.isEnabled = false

        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (!ItchWeb.isItchPage(Uri.parse(url))) {
            showNotice("This address is not an itch.io page, so it cannot open here.")
            return
        }

        desktopLayout = savedInstanceState?.getBoolean(STATE_DESKTOP, true) ?: true
        configureWebView()
        binding.webView.loadUrl(url)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_DESKTOP, desktopLayout)
    }

    private fun configureWebView() {
        val webView = binding.webView
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setGeolocationEnabled(false)
            builtInZoomControls = true
            displayZoomControls = false
        }
        applyLayoutMode()

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.loadProgress.progress = newProgress
                binding.loadProgress.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: WebChromeClient.FileChooserParams?
            ): Boolean {
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = filePathCallback
                filePicker.launch("*/*")
                return true
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val req = request ?: return false
                if (!req.isForMainFrame || ItchWeb.isItchPage(req.url)) return false
                openExternally(req.url)
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                loadFailed = false
                binding.themeEditorButton.isEnabled = false
                binding.noticeText.visibility = View.GONE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                binding.addressText.text = url?.substringBefore('?').orEmpty()
                invalidateOptionsMenu()

                val pageUri = runCatching { Uri.parse(url.orEmpty()) }.getOrNull()
                val isLoginPage = url?.contains("/login", ignoreCase = true) == true
                binding.themeEditorButton.isEnabled = themeEditorEnabled &&
                    !loadFailed && !isLoginPage && pageUri?.let(ItchWeb::isItchPage) == true

                // The login page means the shared session is not signed in. Say so instead of
                // letting the user wonder why no editor controls appear.
                if (!loadFailed && isLoginPage) {
                    showNotice(
                        "Not signed in. Open the Account tab, sign in, then come back and tap Reload."
                    )
                } else if (themeEditorEnabled && !loadFailed && desktopLayout &&
                    pageUri?.let(ItchWeb::isItchPage) == true) {
                    // itch.io hides this control at phone-sized viewport widths. Reveal the real
                    // control when the signed-in account is allowed to edit this project.
                    binding.webView.evaluateJavascript(ItchWeb.REVEAL_THEME_EDITOR_SCRIPT, null)
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    loadFailed = true
                    showNotice(
                        "The page did not load (${error?.description ?: "unknown error"}). " +
                            "Check the connection, then tap Reload."
                    )
                }
            }
        }
    }

    private var loadFailed = false

    /** Desktop layout uses a desktop user agent and a wide viewport. The phone layout uses the defaults. */
    private fun applyLayoutMode() {
        val settings = binding.webView.settings
        val defaultAgent = WebSettings.getDefaultUserAgent(this)
        settings.userAgentString = if (desktopLayout) {
            ItchWeb.desktopUserAgent(defaultAgent)
        } else {
            defaultAgent
        }
        settings.useWideViewPort = desktopLayout
        settings.loadWithOverviewMode = desktopLayout
    }

    private fun showNotice(message: String) {
        binding.noticeText.text = message
        binding.noticeText.visibility = View.VISIBLE
    }

    /**
     * Phone-friendly fallback for itch.io's hidden Edit Theme control. It clicks the original
     * site control, so itch.io still enforces the signed-in account's normal edit permissions.
     */
    private fun openThemeEditorControl() {
        if (!themeEditorEnabled) return
        binding.themeEditorButton.isEnabled = false
        binding.webView.evaluateJavascript(ItchWeb.OPEN_THEME_EDITOR_SCRIPT) { result ->
            binding.themeEditorButton.isEnabled = true
            when (result?.trim('"')) {
                "clicked" -> binding.noticeText.visibility = View.GONE
                "not-found" -> showNotice(
                    "itch.io did not provide an Edit Theme control on this page. " +
                        "Open the Account tab, sign in with the project owner account, then reload."
                )
                else -> showNotice(
                    "Could not open the theme editor. Reload the page and try again."
                )
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.itch_page_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_layout)?.title =
            if (desktopLayout) "Use phone layout" else "Use desktop layout"
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            finish()
            true
        }
        R.id.action_layout -> {
            desktopLayout = !desktopLayout
            applyLayoutMode()
            binding.webView.reload()
            invalidateOptionsMenu()
            true
        }
        R.id.action_reload -> {
            binding.webView.reload()
            true
        }
        R.id.action_browser -> {
            binding.webView.url?.let { openExternally(Uri.parse(it)) }
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun openExternally(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No app on this phone can open that link.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        if (::binding.isInitialized) {
            val webView = binding.webView
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }
}
