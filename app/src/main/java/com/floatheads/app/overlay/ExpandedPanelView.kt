package com.floatheads.app.overlay

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.floatheads.app.data.BubbleItem
import com.floatheads.app.data.BubbleSettings
import com.floatheads.app.data.BubbleType
import com.floatheads.app.util.UiUtils

/**
 * Messenger-style expanded floating window hosting cached WebViews (for Messenger, Gmail,
 * WhatsApp Web, custom URLs), an auto-saving Quick Notes pad, and a mini Calculator.
 */
class ExpandedPanelView(
    private val context: Context,
    private val windowManager: WindowManager,
    private val getNoteText: () -> String,
    private val saveNoteText: (String) -> Unit,
    private val onActiveBubbleChanged: (BubbleItem) -> Unit,
    private val onMinimize: () -> Unit,
    private val onOpenAppManager: () -> Unit,
    private val onCloseAll: () -> Unit
) {
    private var rootView: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var tabStripContainer: LinearLayout? = null
    private var titleView: TextView? = null
    private var urlBarContainer: LinearLayout? = null
    private var urlInput: EditText? = null
    private var progressBar: ProgressBar? = null
    private var contentHost: FrameLayout? = null
    private var resizeButton: TextView? = null
    private var backButton: TextView? = null
    private var reloadButton: TextView? = null
    private var externalButton: TextView? = null

    private val webViewCache = mutableMapOf<String, WebView>()
    private var notesView: View? = null
    private var noteInput: EditText? = null
    private var noteCounter: TextView? = null
    private var calcView: MiniCalculatorView? = null

    private var shortcuts: List<BubbleItem> = emptyList()
    private var activeItem: BubbleItem? = null
    private var settings: BubbleSettings = BubbleSettings()
    private var isTallMode = false

    val isShowing: Boolean get() = rootView != null && rootView?.visibility == View.VISIBLE

    fun show(
        items: List<BubbleItem>,
        targetItem: BubbleItem,
        newSettings: BubbleSettings
    ) {
        this.shortcuts = items
        this.settings = newSettings
        this.activeItem = targetItem

        if (rootView == null) {
            buildPanelView()
        }
        refreshTabs()
        selectBubble(targetItem)
        applyPanelDimensions()
        rootView?.let { view ->
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.translationY = -UiUtils.dpToPx(context, 18).toFloat()
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(200)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    fun updateData(items: List<BubbleItem>, newSettings: BubbleSettings) {
        val desktopChanged = this.settings.desktopMode != newSettings.desktopMode
        this.shortcuts = items
        this.settings = newSettings

        // Drop cached WebViews for deleted shortcuts
        val validIds = items.map { it.id }.toSet()
        val removedIds = webViewCache.keys.filter { it !in validIds }
        removedIds.forEach { id ->
            webViewCache.remove(id)?.let { wv ->
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            }
        }

        if (desktopChanged) {
            webViewCache.values.forEach { applyUserAgent(it) }
        }

        if (rootView != null) {
            refreshTabs()
            val currentId = activeItem?.id
            val next = items.firstOrNull { it.id == currentId } ?: items.firstOrNull()
            if (next != null) {
                selectBubble(next)
            }
        }
    }

    fun hide() {
        rootView?.let { view ->
            hideKeyboard(view)
            view.visibility = View.GONE
        }
    }

    fun onConfigurationChanged() {
        if (rootView != null) {
            applyPanelDimensions()
        }
    }

    fun destroy() {
        hide()
        webViewCache.values.forEach { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
        webViewCache.clear()
        rootView?.let { runCatching { windowManager.removeView(it) } }
        rootView = null
        panelParams = null
        notesView = null
        calcView = null
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildPanelView() {
        val root = object : LinearLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    handleBackPress()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            elevation = UiUtils.dpToPx(context, 18).toFloat()
            background = UiUtils.createRoundedDrawable(
                colorInt = Color.parseColor("#161922"),
                cornerRadiusPx = UiUtils.dpToPx(context, 22).toFloat(),
                strokeColor = Color.parseColor("#33FFFFFF"),
                strokeWidthPx = UiUtils.dpToPx(context, 1)
            )
            clipToOutline = true
        }

        // Top Messenger-style horizontal chat head switcher strip
        val stripRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0E1117"))
            setPadding(
                UiUtils.dpToPx(context, 10),
                UiUtils.dpToPx(context, 8),
                UiUtils.dpToPx(context, 10),
                UiUtils.dpToPx(context, 6)
            )
        }

        val tabsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val tabsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tabsScroll.addView(tabsContainer)
        stripRow.addView(tabsScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        this.tabStripContainer = tabsContainer

        // Right-side "+" manage button on the bubble strip
        val addBtn = makeCircleIconButton("+", "#262C3A", Color.WHITE, 36) {
            onMinimize()
            onOpenAppManager()
        }
        stripRow.addView(
            addBtn,
            LinearLayout.LayoutParams(
                UiUtils.dpToPx(context, 36),
                UiUtils.dpToPx(context, 36)
            ).apply {
                leftMargin = UiUtils.dpToPx(context, 6)
            }
        )
        root.addView(stripRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Drag handle + title + window controls toolbar
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#1D2230"))
            setPadding(
                UiUtils.dpToPx(context, 12),
                UiUtils.dpToPx(context, 6),
                UiUtils.dpToPx(context, 8),
                UiUtils.dpToPx(context, 6)
            )
            setOnTouchListener(PanelDragListener())
        }

        val handleBar = View(context).apply {
            background = UiUtils.createRoundedDrawable(
                colorInt = Color.parseColor("#55FFFFFF"),
                cornerRadiusPx = UiUtils.dpToPx(context, 2).toFloat()
            )
        }
        toolbar.addView(
            handleBar,
            LinearLayout.LayoutParams(UiUtils.dpToPx(context, 4), UiUtils.dpToPx(context, 22)).apply {
                rightMargin = UiUtils.dpToPx(context, 10)
            }
        )

        val title = TextView(context).apply {
            text = "FloatHeads"
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
        }
        toolbar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        this.titleView = title

        val backBtn = makeToolbarButton("←") { navigateBack() }
        val reloadBtn = makeToolbarButton("↻") { activeWebView()?.reload() }
        val extBtn = makeToolbarButton("↗") { openCurrentExternally() }
        val sizeBtn = makeToolbarButton("⤢") { toggleHeightMode() }
        val minBtn = makeToolbarButton("—") { onMinimize() }
        val closeBtn = makeToolbarButton("×") { onCloseAll() }

        this.backButton = backBtn
        this.reloadButton = reloadBtn
        this.externalButton = extBtn
        this.resizeButton = sizeBtn

        listOf(backBtn, reloadBtn, extBtn, sizeBtn, minBtn, closeBtn).forEach { btn ->
            toolbar.addView(
                btn,
                LinearLayout.LayoutParams(UiUtils.dpToPx(context, 32), UiUtils.dpToPx(context, 32))
            )
        }
        root.addView(toolbar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Compact URL / search bar (only visible for WEB shortcuts)
        val urlRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#141822"))
            setPadding(
                UiUtils.dpToPx(context, 10),
                UiUtils.dpToPx(context, 5),
                UiUtils.dpToPx(context, 10),
                UiUtils.dpToPx(context, 5)
            )
        }
        val urlField = EditText(context).apply {
            hint = "Enter URL or search..."
            setHintTextColor(Color.parseColor("#6E778B"))
            setTextColor(Color.parseColor("#E5E9F2"))
            textSize = 12.5f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = UiUtils.createRoundedDrawable(
                colorInt = Color.parseColor("#222838"),
                cornerRadiusPx = UiUtils.dpToPx(context, 12).toFloat()
            )
            setPadding(
                UiUtils.dpToPx(context, 12),
                UiUtils.dpToPx(context, 6),
                UiUtils.dpToPx(context, 12),
                UiUtils.dpToPx(context, 6)
            )
            setOnEditorActionListener { v, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    val normalized = UiUtils.normalizeUrl(v.text?.toString().orEmpty())
                    if (normalized.isNotBlank()) {
                        activeWebView()?.loadUrl(normalized)
                        hideKeyboard(v)
                    }
                    true
                } else {
                    false
                }
            }
        }
        urlRow.addView(urlField, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiUtils.dpToPx(context, 32)))
        this.urlBarContainer = urlRow
        this.urlInput = urlField
        root.addView(urlRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Slim loading bar
        val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            progressDrawable.setColorFilter(
                Color.parseColor("#0084FF"),
                android.graphics.PorterDuff.Mode.SRC_IN
            )
        }
        this.progressBar = progress
        root.addView(progress, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiUtils.dpToPx(context, 3)))

        // Content host (swaps cached WebViews, Quick Notes, Mini Calculator)
        val host = FrameLayout(context).apply {
            setBackgroundColor(Color.parseColor("#111318"))
        }
        this.contentHost = host
        root.addView(host, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        this.rootView = root

        val (screenW, screenH) = screenSize()
        val panelW = (screenW - UiUtils.dpToPx(context, 20)).coerceAtLeast(UiUtils.dpToPx(context, 280))
        val panelH = computePanelHeight(screenH)

        val params = WindowManager.LayoutParams(
            panelW,
            panelH,
            overlayType(),
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = UiUtils.dpToPx(context, 48)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        this.panelParams = params
        windowManager.addView(root, params)
    }

    private fun refreshTabs() {
        val container = tabStripContainer ?: return
        container.removeAllViews()
        val currentId = activeItem?.id
        shortcuts.forEach { item ->
            val isSelected = item.id == currentId
            val baseColor = UiUtils.parseColorSafe(item.colorHex)
            val circle = TextView(context).apply {
                text = item.displayBadge()
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                alpha = if (isSelected) 1f else 0.72f
                background = UiUtils.createCircleDrawable(
                    colorInt = baseColor,
                    strokeColor = if (isSelected) Color.WHITE else Color.parseColor("#33FFFFFF"),
                    strokeWidthPx = UiUtils.dpToPx(context, if (isSelected) 2.5f else 1f)
                )
                scaleX = if (isSelected) 1.06f else 0.94f
                scaleY = if (isSelected) 1.06f else 0.94f
                contentDescription = item.title
                setOnClickListener { selectBubble(item) }
            }
            val size = UiUtils.dpToPx(context, 38)
            container.addView(
                circle,
                LinearLayout.LayoutParams(size, size).apply {
                    rightMargin = UiUtils.dpToPx(context, 8)
                }
            )
        }
    }

    private fun selectBubble(item: BubbleItem) {
        this.activeItem = item
        onActiveBubbleChanged(item)
        titleView?.text = item.title
        refreshTabs()

        val host = contentHost ?: return
        host.removeAllViews()

        val isWeb = item.type == BubbleType.WEB
        urlBarContainer?.visibility = if (isWeb) View.VISIBLE else View.GONE
        backButton?.visibility = if (isWeb) View.VISIBLE else View.GONE
        reloadButton?.visibility = if (isWeb) View.VISIBLE else View.GONE
        externalButton?.visibility = if (isWeb) View.VISIBLE else View.GONE
        progressBar?.visibility = View.GONE

        when (item.type) {
            BubbleType.WEB -> {
                val webView = getOrCreateWebView(item)
                (webView.parent as? ViewGroup)?.removeView(webView)
                host.addView(
                    webView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                urlInput?.setText(webView.url ?: item.url)
            }

            BubbleType.NOTES -> {
                val nView = getOrCreateNotesView()
                (nView.parent as? ViewGroup)?.removeView(nView)
                host.addView(
                    nView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            }

            BubbleType.CALCULATOR -> {
                val cView = calcView ?: MiniCalculatorView(context).also { calcView = it }
                (cView.parent as? ViewGroup)?.removeView(cView)
                host.addView(
                    cView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun getOrCreateWebView(item: BubbleItem): WebView {
        webViewCache[item.id]?.let { return it }

        val webView = WebView(context).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                loadsImagesAutomatically = true
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                mediaPlaybackRequiresUserGesture = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            applyUserAgent(this)

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    if (view === activeWebView()) {
                        progressBar?.let { bar ->
                            bar.progress = newProgress
                            bar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                        }
                    }
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    val scheme = uri.scheme?.lowercase().orEmpty()
                    if (scheme == "http" || scheme == "https") {
                        return false
                    }
                    // Delegate intent/mailto/tel links to Android apps
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                    return true
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (view === activeWebView() && !url.isNullOrBlank()) {
                        if (urlInput?.hasFocus() != true) {
                            urlInput?.setText(url)
                        }
                    }
                }
            }

            val initialUrl = UiUtils.normalizeUrl(item.url)
            if (initialUrl.isNotBlank()) {
                loadUrl(initialUrl)
            }
        }
        webViewCache[item.id] = webView
        return webView
    }

    private fun applyUserAgent(webView: WebView) {
        val defaultUa = WebSettings.getDefaultUserAgent(context)
        webView.settings.userAgentString = if (settings.desktopMode) {
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        } else {
            defaultUa
        }
    }

    private fun getOrCreateNotesView(): View {
        notesView?.let { return it }

        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#13161E"))
            val pad = UiUtils.dpToPx(context, 14)
            setPadding(pad, pad, pad, pad)
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val counter = TextView(context).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#8A93A6"))
        }
        headerRow.addView(counter, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        this.noteCounter = counter

        val copyBtn = makeChipButton("Copy", "#232A3B") {
            val text = noteInput?.text?.toString().orEmpty()
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("FloatHeads Note", text))
            Toast.makeText(context, "Note copied", Toast.LENGTH_SHORT).show()
        }
        val clearBtn = makeChipButton("Clear", "#3B2326") {
            noteInput?.setText("")
            saveNoteText("")
        }
        headerRow.addView(copyBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = UiUtils.dpToPx(context, 8)
        })
        headerRow.addView(clearBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        wrapper.addView(headerRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = UiUtils.dpToPx(context, 10)
        })

        val initialText = getNoteText()
        val editor = EditText(context).apply {
            hint = "Jot down quick notes over any app...\nEverything saves automatically."
            setHintTextColor(Color.parseColor("#606A7E"))
            setTextColor(Color.parseColor("#F1F4FA"))
            textSize = 15f
            gravity = Gravity.TOP or Gravity.START
            setText(initialText)
            background = UiUtils.createRoundedDrawable(
                colorInt = Color.parseColor("#1B202C"),
                cornerRadiusPx = UiUtils.dpToPx(context, 14).toFloat(),
                strokeColor = Color.parseColor("#2A3245"),
                strokeWidthPx = UiUtils.dpToPx(context, 1)
            )
            val ep = UiUtils.dpToPx(context, 14)
            setPadding(ep, ep, ep, ep)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val value = s?.toString().orEmpty()
                    saveNoteText(value)
                    counter.text = "${value.length} chars · Auto-saved"
                }
            })
        }
        counter.text = "${initialText.length} chars · Auto-saved"
        this.noteInput = editor
        wrapper.addView(editor, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        this.notesView = wrapper
        return wrapper
    }

    private fun activeWebView(): WebView? {
        val current = activeItem ?: return null
        if (current.type != BubbleType.WEB) return null
        return webViewCache[current.id]
    }

    private fun navigateBack() {
        val wv = activeWebView()
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            Toast.makeText(context, "No previous page", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleBackPress() {
        val wv = activeWebView()
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onMinimize()
        }
    }

    private fun openCurrentExternally() {
        val url = activeWebView()?.url ?: activeItem?.url.orEmpty()
        if (url.isBlank()) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(UiUtils.normalizeUrl(url))).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            onMinimize()
        }.onFailure {
            Toast.makeText(context, "Unable to open externally", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleHeightMode() {
        isTallMode = !isTallMode
        resizeButton?.text = if (isTallMode) "⤡" else "⤢"
        applyPanelDimensions()
    }

    private fun applyPanelDimensions() {
        val view = rootView ?: return
        val params = panelParams ?: return
        val (screenW, screenH) = screenSize()
        params.width = (screenW - UiUtils.dpToPx(context, 20)).coerceAtLeast(UiUtils.dpToPx(context, 280))
        params.height = computePanelHeight(screenH)
        params.y = params.y.coerceIn(UiUtils.dpToPx(context, 28), (screenH - params.height - UiUtils.dpToPx(context, 24)).coerceAtLeast(UiUtils.dpToPx(context, 28)))
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun computePanelHeight(screenH: Int): Int {
        val ratio = if (isTallMode) 0.78f else 0.56f
        val minH = UiUtils.dpToPx(context, 360)
        return (screenH * ratio).toInt().coerceAtLeast(minH).coerceAtMost((screenH * 0.85f).toInt())
    }

    private fun makeToolbarButton(symbol: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = symbol
            textSize = 15f
            setTextColor(Color.parseColor("#DDE3F0"))
            gravity = Gravity.CENTER
            setOnClickListener { onClick() }
        }

    private fun makeCircleIconButton(
        symbol: String,
        bgHex: String,
        fgColor: Int,
        sizeDp: Int,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = symbol
        textSize = 18f
        setTextColor(fgColor)
        gravity = Gravity.CENTER
        background = UiUtils.createCircleDrawable(Color.parseColor(bgHex))
        minimumWidth = UiUtils.dpToPx(context, sizeDp)
        minimumHeight = UiUtils.dpToPx(context, sizeDp)
        setOnClickListener { onClick() }
    }

    private fun makeChipButton(label: String, bgHex: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            textSize = 12f
            setTextColor(Color.WHITE)
            background = UiUtils.createRoundedDrawable(
                colorInt = Color.parseColor(bgHex),
                cornerRadiusPx = UiUtils.dpToPx(context, 10).toFloat()
            )
            setPadding(
                UiUtils.dpToPx(context, 12),
                UiUtils.dpToPx(context, 6),
                UiUtils.dpToPx(context, 12),
                UiUtils.dpToPx(context, 6)
            )
            setOnClickListener { onClick() }
        }

    private fun hideKeyboard(view: View) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
    }

    private inner class PanelDragListener : View.OnTouchListener {
        private var startY = 0
        private var touchStartY = 0f

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val root = rootView ?: return false
            val params = panelParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = params.y
                    touchStartY = event.rawY
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val (_, screenH) = screenSize()
                    val delta = (event.rawY - touchStartY).toInt()
                    params.y = (startY + delta).coerceIn(
                        UiUtils.dpToPx(context, 24),
                        (screenH - params.height - UiUtils.dpToPx(context, 16)).coerceAtLeast(UiUtils.dpToPx(context, 24))
                    )
                    runCatching { windowManager.updateViewLayout(root, params) }
                    return true
                }
            }
            return false
        }
    }
}
