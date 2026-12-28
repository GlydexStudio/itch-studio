package com.glydexstudio.itchstudio.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.glydexstudio.itchstudio.data.WorkspaceStore
import com.glydexstudio.itchstudio.databinding.FragmentAccountBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * itch.io sign-in inside the app. Only itch.io pages load in this WebView. Any other link
 * opens in the phone's normal browser. No JavaScript bridge is exposed, so the page cannot
 * call into the app.
 */
class AccountFragment : Fragment() {

    companion object {
        const val LOGIN_URL = "https://itch.io/login"
    }

    private var _binding: FragmentAccountBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAccountBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        configureWebView()
        binding.reloadButton.setOnClickListener { binding.webView.reload() }
        binding.clearSessionButton.setOnClickListener { confirmClearSession() }
        if (binding.webView.url == null) {
            binding.webView.loadUrl(LOGIN_URL)
        }
    }

    override fun onDestroyView() {
        _binding?.webView?.let { webView ->
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
        _binding = null
        super.onDestroyView()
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
            mediaPlaybackRequiresUserGesture = true
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                val b = _binding ?: return
                b.loadProgress.progress = newProgress
                b.loadProgress.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val req = request ?: return false
                if (!req.isForMainFrame) return false
                val uri = req.url
                if (isItchPage(uri)) return false
                openExternally(uri)
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                _binding?.accountStatus?.text = "Showing ${url?.substringBefore('?') ?: "itch.io"}"
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    _binding?.accountStatus?.text =
                        "The page did not load: ${error?.description ?: "unknown error"}. Check your connection, then tap Reload."
                }
            }
        }
    }

    private fun isItchPage(uri: Uri): Boolean {
        val host = uri.host ?: return false
        return uri.scheme == "https" && (host == "itch.io" || host.endsWith(".itch.io"))
    }

    private fun openExternally(uri: Uri) {
        val context = context ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "No app on this phone can open that link.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmClearSession() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Clear the itch.io session?")
            .setMessage("You will need to sign in again. Your local notes are not affected.")
            .setPositiveButton("Clear") { _, _ -> clearSession() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun clearSession() {
        val appContext = requireContext().applicationContext
        val cookies = CookieManager.getInstance()
        cookies.removeAllCookies { _ ->
            cookies.flush()
            _binding?.webView?.post { _binding?.webView?.loadUrl(LOGIN_URL) }
        }
        WebStorage.getInstance().deleteAllData()
        _binding?.webView?.apply {
            clearCache(true)
            clearHistory()
        }
        _binding?.accountStatus?.text = "Session cleared. Sign in again to continue."

        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            WorkspaceStore.get(appContext).log("Cleared the itch.io browser session")
        }
    }
}
