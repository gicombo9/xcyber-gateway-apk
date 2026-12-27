package com.xcyber.gateway

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.net.URLEncoder

class MainActivity : AppCompatActivity() {

    private lateinit var rootLayout: FrameLayout
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var webView: WebView
    private lateinit var menuBtn: ImageButton
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val prefs by lazy { getSharedPreferences("xcyber_cfg", Context.MODE_PRIVATE) }
    private val defaultGatewayUrl = "http://192.168.1.70:8095"

    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = filePathCallback ?: return@registerForActivityResult
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        cb.onReceiveValue(uris)
        filePathCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#060B16"))
        }

        swipeRefresh = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(Color.parseColor("#0EA5E9"), Color.parseColor("#10B981"))
            setProgressBackgroundColorSchemeColor(Color.parseColor("#0F172A"))
        }

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#060B16"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = true
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val targetHost = Uri.parse(getGatewayUrl()).host
                if (uri.scheme in listOf("http", "https") && uri.host == targetHost) {
                    return false
                }
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (_: Exception) {
                    false
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                swipeRefresh.isRefreshing = false
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    swipeRefresh.isRefreshing = false
                    showOfflinePage(getGatewayUrl())
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                swipeRefresh.visibility = View.GONE
                menuBtn.visibility = View.GONE
                rootLayout.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                setFullscreenBars(true)
            }

            override fun onHideCustomView() {
                val v = customView ?: return
                rootLayout.removeView(v)
                customView = null
                customViewCallback?.onCustomViewHidden()
                customViewCallback = null
                swipeRefresh.visibility = View.VISIBLE
                menuBtn.visibility = View.VISIBLE
                setFullscreenBars(false)
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                return try {
                    val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    filePickerLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }
        }

        swipeRefresh.setOnChildScrollUpCallback { _, _ -> webView.scrollY > 0 }
        swipeRefresh.setOnRefreshListener { webView.reload() }
        swipeRefresh.addView(webView)
        rootLayout.addView(swipeRefresh)

        menuBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_manage)
            setColorFilter(Color.WHITE)
            setBackgroundColor(Color.parseColor("#CC0F172A"))
            alpha = 0.72f
            setOnClickListener { showQuickMenu() }
            val lp = FrameLayout.LayoutParams(dp(42), dp(42), Gravity.BOTTOM or Gravity.START).apply {
                setMargins(dp(14), dp(14), dp(14), dp(18))
            }
            layoutParams = lp
        }
        rootLayout.addView(menuBtn)

        setContentView(rootLayout)
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val base = getGatewayUrl().trimEnd('/')
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            if (!shared.isNullOrEmpty()) {
                val url = "$base/share?url=" + URLEncoder.encode(shared, "UTF-8")
                webView.loadUrl(url)
                return
            }
        }
        webView.loadUrl(base)
    }

    private fun getGatewayUrl(): String {
        return prefs.getString("gateway_url", defaultGatewayUrl) ?: defaultGatewayUrl
    }

    private fun showQuickMenu() {
        val items = arrayOf(
            "تحديث الصفحة",
            "وضع PiP (صورة داخل صورة)",
            "تغيير عنوان البوابة (IP)",
            "العودة إلى الرئيسية"
        )
        AlertDialog.Builder(this)
            .setTitle("X-Cyber Gateway")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> webView.reload()
                    1 -> enterPiP()
                    2 -> showChangeUrlDialog()
                    3 -> webView.loadUrl(getGatewayUrl())
                }
            }
            .show()
    }

    private fun showChangeUrlDialog() {
        val input = EditText(this).apply {
            setText(getGatewayUrl())
            hint = "http://192.168.1.70:8095"
            setSingleLine(true)
        }
        val pad = dp(20)
        val box = LinearLayout(this).apply {
            setPadding(pad, dp(10), pad, 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(this)
            .setTitle("عنوان بوابة X-Cyber")
            .setMessage("أدخل عنوان Docker على الشبكة المحلية:")
            .setView(box)
            .setPositiveButton("حفظ واتصال") { _, _ ->
                var u = input.text.toString().trim().trimEnd('/')
                if (u.isNotEmpty() && !u.startsWith("http://") && !u.startsWith("https://")) {
                    u = "http://$u"
                }
                if (u.isNotEmpty()) {
                    prefs.edit().putString("gateway_url", u).apply()
                    webView.loadUrl(u)
                    Toast.makeText(this, "تم حفظ العنوان: $u", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showOfflinePage(url: String) {
        val html = """
            <!DOCTYPE html><html lang="ar" dir="rtl"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <style>
              body{margin:0;height:100vh;display:flex;align-items:center;justify-content:center;
                   background:#060B16;color:#f1f5f9;font-family:sans-serif;text-align:center;padding:24px;}
              .card{background:#0F172A;border:1px solid #263248;border-radius:16px;padding:22px;max-width:340px;}
              h2{margin:0 0 10px;color:#38bdf8;font-size:18px;}
              p{color:#94a3b8;font-size:13px;line-height:1.6;}
              code{color:#e2e8f0;direction:ltr;display:inline-block;}
              button{margin-top:14px;padding:10px 18px;border:0;border-radius:10px;
                     background:#0EA5E9;color:#fff;font-weight:700;font-size:14px;}
            </style></head><body><div class="card">
              <h2>تعذر الاتصال بالبوابة</h2>
              <p>تأكد أن الهاتف على نفس شبكة Wi-Fi وأن حاوية Docker شغّالة على:<br><code>$url</code></p>
              <button onclick="location.href='$url'">إعادة المحاولة</button>
            </div></body></html>
        """.trimIndent()
        webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }

    private fun enterPiP() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            } catch (_: Exception) {
                Toast.makeText(this, "جهازك لا يدعم PiP هنا", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        menuBtn.visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
    }

    @Suppress("DEPRECATION")
    private fun setFullscreenBars(enabled: Boolean) {
        if (enabled) {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            customView != null -> webView.webChromeClient?.onHideCustomView()
            webView.canGoBack() -> webView.goBack()
            else -> super.onBackPressed()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
