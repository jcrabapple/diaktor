package com.hermes.android.ui.chat

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Functions
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.ByteArrayInputStream
import kotlinx.coroutines.delay

enum class RichPreviewKind(val label: String) {
    PREVIEW("Preview"),
    MERMAID("Mermaid"),
    SVG("SVG"),
    HTML("HTML Report"),
}

/**
 * TeX math helpers: detects safe inline math while ignoring currency patterns like `$5 and $10`,
 * and converts TeX expressions to crisp Unicode typographic math for instant native rendering.
 */
object TexMathRenderer {
    private val GREEK_AND_SYMBOLS: Map<String, String> = linkedMapOf(
        "\\alpha" to "α", "\\beta" to "β", "\\gamma" to "γ", "\\delta" to "δ",
        "\\epsilon" to "ε", "\\varepsilon" to "ε", "\\zeta" to "ζ", "\\eta" to "η",
        "\\theta" to "θ", "\\vartheta" to "ϑ", "\\iota" to "ι", "\\kappa" to "κ",
        "\\lambda" to "λ", "\\mu" to "μ", "\\nu" to "ν", "\\xi" to "ξ",
        "\\pi" to "π", "\\rho" to "ρ", "\\sigma" to "σ", "\\tau" to "τ",
        "\\upsilon" to "υ", "\\phi" to "φ", "\\varphi" to "ϕ", "\\chi" to "χ",
        "\\psi" to "ψ", "\\omega" to "ω",
        "\\Gamma" to "Γ", "\\Delta" to "Δ", "\\Theta" to "Θ", "\\Lambda" to "Λ",
        "\\Xi" to "Ξ", "\\Pi" to "Π", "\\Sigma" to "Σ", "\\Phi" to "Φ",
        "\\Psi" to "Ψ", "\\Omega" to "Ω",
        "\\infty" to "∞", "\\partial" to "∂", "\\nabla" to "∇",
        "\\sum" to "∑", "\\prod" to "∏", "\\int" to "∫", "\\oint" to "∮",
        "\\pm" to "±", "\\mp" to "∓", "\\times" to "×", "\\cdot" to "·", "\\div" to "÷",
        "\\leq" to "≤", "\\le" to "≤", "\\geq" to "≥", "\\ge" to "≥",
        "\\neq" to "≠", "\\ne" to "≠", "\\approx" to "≈", "\\equiv" to "≡", "\\sim" to "∼",
        "\\propto" to "∝", "\\forall" to "∀", "\\exists" to "∃", "\\neg" to "¬",
        "\\land" to "∧", "\\lor" to "∨", "\\in" to "∈", "\\notin" to "∉",
        "\\subset" to "⊂", "\\subseteq" to "⊆", "\\supset" to "⊃", "\\supseteq" to "⊇",
        "\\cup" to "∪", "\\cap" to "∩", "\\emptyset" to "∅", "\\varnothing" to "∅",
        "\\rightarrow" to "→", "\\to" to "→", "\\leftarrow" to "←", "\\leftrightarrow" to "↔",
        "\\Rightarrow" to "⇒", "\\Leftarrow" to "⇐", "\\Leftrightarrow" to "⇔", "\\iff" to "⟺",
        "\\mapsto" to "↦", "\\ldots" to "…", "\\cdots" to "⋯", "\\dots" to "…",
        "\\degree" to "°", "\\circ" to "∘", "\\star" to "★", "\\langle" to "⟨", "\\rangle" to "⟩",
        "\\mathbb{R}" to "ℝ", "\\mathbb{N}" to "ℕ", "\\mathbb{Z}" to "ℤ", "\\mathbb{Q}" to "ℚ", "\\mathbb{C}" to "ℂ",
        "\\," to " ", "\\;" to " ", "\\:" to " ", "\\!" to "", "\\quad" to "  ", "\\qquad" to "    ",
    )

    private val SUPERSCRIPTS = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾',
        'n' to 'ⁿ', 'i' to 'ⁱ', 'x' to 'ˣ', 'y' to 'ʸ', 'k' to 'ᵏ',
        'a' to 'ᵃ', 'b' to 'ᵇ', 'c' to 'ᶜ', 'd' to 'ᵈ', 'e' to 'ᵉ',
        'm' to 'ᵐ', 't' to 'ᵗ',
    )

    private val SUBSCRIPTS = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
        'a' to 'ₐ', 'e' to 'ₑ', 'i' to 'ᵢ', 'j' to 'ⱼ', 'k' to 'ₖ',
        'm' to 'ₘ', 'n' to 'ₙ', 'o' to 'ₒ', 'p' to 'ₚ', 'r' to 'ᵣ',
        's' to 'ₛ', 't' to 'ₜ', 'u' to 'ᵤ', 'v' to 'ᵥ', 'x' to 'ₓ',
    )

    private val CURRENCY_LIKE_RE = Regex("""^\d[\d,]*(?:\.\d+)?(?:\s+[A-Za-z].*)?$""")
    private val PURE_PROSE_WORDS_RE = Regex("""^[A-Za-z]+(?:\s+[A-Za-z]+){2,}$""")

    /**
     * Guard against false-positive currency spans like `"$5 and $10"` or `"$100 for $200"`.
     */
    fun isLikelyInlineDollarMath(inner: String): Boolean {
        if (inner.isEmpty() || inner.startsWith(" ") || inner.endsWith(" ")) return false
        if (inner.contains('\n')) return false
        if (CURRENCY_LIKE_RE.matches(inner)) return false
        if (PURE_PROSE_WORDS_RE.matches(inner)) return false
        return true
    }

    fun renderUnicode(rawTex: String): String {
        var s = rawTex.trim()
            .replace("\\left", "")
            .replace("\\right", "")
            .replace("\\displaystyle", "")
            .replace("\\textstyle", "")
            .replace("\\\\", "\n")

        // Unwrap formatting macros: \text{...}, \mathrm{...}, \mathbf{...}, \operatorname{...}
        s = unwrapUnaryMacro(s, "\\text")
        s = unwrapUnaryMacro(s, "\\mathrm")
        s = unwrapUnaryMacro(s, "\\mathbf")
        s = unwrapUnaryMacro(s, "\\mathit")
        s = unwrapUnaryMacro(s, "\\mathcal")
        s = unwrapUnaryMacro(s, "\\operatorname")

        // Expand \frac{a}{b} -> (a)/(b) or a/b
        s = replaceFractions(s)

        // Expand \sqrt{x} -> √(x) or √x
        s = replaceSqrt(s)

        // Replace longer command names first so \varepsilon beats \var; require word boundary for alpha macros so \inf / \top aren't mangled.
        for ((cmd, sym) in GREEK_AND_SYMBOLS.entries.sortedByDescending { it.key.length }) {
            val isAlphaMacro = cmd.length > 1 && cmd[1].isLetter() && cmd.last().isLetter()
            s = if (isAlphaMacro) {
                s.replace(Regex(Regex.escape(cmd) + "(?![A-Za-z])"), Regex.escapeReplacement(sym))
            } else {
                s.replace(cmd, sym)
            }
        }

        // Convert superscripts ^{...} / ^x and subscripts _{...} / _x
        s = replaceScripts(s, '^', SUPERSCRIPTS)
        s = replaceScripts(s, '_', SUBSCRIPTS)

        return s.replace(Regex("""[ \t]{2,}"""), " ").trim()
    }

    private fun unwrapUnaryMacro(input: String, macro: String): String {
        var cur = input
        while (true) {
            val idx = cur.indexOf("$macro{")
            if (idx < 0) break
            val openBrace = idx + macro.length
            val closeBrace = findMatchingBrace(cur, openBrace) ?: break
            val inner = cur.substring(openBrace + 1, closeBrace)
            cur = cur.substring(0, idx) + inner + cur.substring(closeBrace + 1)
        }
        return cur
    }

    private fun replaceFractions(input: String): String {
        var cur = input
        var searchFrom = 0
        while (searchFrom < cur.length) {
            val idx = cur.indexOf("\\frac{", startIndex = searchFrom)
            if (idx < 0) break
            val open1 = idx + 5
            val close1 = findMatchingBrace(cur, open1) ?: break
            if (close1 + 1 >= cur.length || cur[close1 + 1] != '{') {
                searchFrom = close1 + 1
                continue
            }
            val open2 = close1 + 1
            val close2 = findMatchingBrace(cur, open2) ?: break
            val num = cur.substring(open1 + 1, close1).trim()
            val den = cur.substring(open2 + 1, close2).trim()
            val formattedNum = if (num.length > 2 && num.any { it in "+- " }) "($num)" else num
            val formattedDen = if (den.length > 2 && den.any { it in "+- " }) "($den)" else den
            val replacement = "$formattedNum/$formattedDen"
            cur = cur.substring(0, idx) + replacement + cur.substring(close2 + 1)
            searchFrom = idx + replacement.length
        }
        return cur
    }

    private fun replaceSqrt(input: String): String {
        var cur = input
        while (true) {
            val idx = cur.indexOf("\\sqrt{")
            if (idx < 0) break
            val open = idx + 5
            val close = findMatchingBrace(cur, open) ?: break
            val inner = cur.substring(open + 1, close).trim()
            val formatted = if (inner.length <= 2) "√$inner" else "√($inner)"
            cur = cur.substring(0, idx) + formatted + cur.substring(close + 1)
        }
        return cur
    }

    private fun replaceScripts(input: String, marker: Char, table: Map<Char, Char>): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            if (input[i] == marker && i + 1 < input.length) {
                if (input[i + 1] == '{') {
                    val close = findMatchingBrace(input, i + 1)
                    if (close != null) {
                        val content = input.substring(i + 2, close)
                        if (content.isNotEmpty() && content.all { it in table }) {
                            content.forEach { sb.append(table[it]) }
                        } else {
                            sb.append(marker).append('(').append(content).append(')')
                        }
                        i = close + 1
                        continue
                    }
                } else {
                    val mapped = table[input[i + 1]]
                    if (mapped != null) {
                        sb.append(mapped)
                        i += 2
                        continue
                    }
                }
            }
            sb.append(input[i])
            i++
        }
        return sb.toString()
    }

    private fun findMatchingBrace(text: String, openIndex: Int): Int? {
        if (openIndex >= text.length || text[openIndex] != '{') return null
        var depth = 0
        for (i in openIndex until text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return null
    }
}

/**
 * Display math card for `$$...$$` and `\[...\]` blocks.
 */
@Composable
fun DisplayMathCard(
    tex: String,
    onCopyTex: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val rendered = remember(tex) { TexMathRenderer.renderUnicode(tex) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("markdown_math_block"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DisableSelection {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cs.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Functions,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Math",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                onCopyTex(tex)
                                copied = true
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("math_block_copy_button"),
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            contentDescription = "Copy TeX",
                            tint = if (copied) cs.primary else cs.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (copied) "Copied" else "Copy TeX",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (copied) cs.primary else cs.onSurfaceVariant,
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = rendered,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = FontFamily.Serif,
                        fontStyle = FontStyle.Italic,
                        lineHeight = 28.sp,
                    ),
                    color = cs.onSurface,
                )
            }
        }
    }
}

/**
 * Isolated themed preview card for `::preview`, Mermaid diagrams, inline SVG, and HTML reports.
 * Blocks all external network requests and cookies by default, provides a Source/Preview toggle,
 * Copy action, and tap-to-expand full-screen interactive modal.
 */
@Composable
fun RichPreviewCard(
    kind: RichPreviewKind,
    title: String,
    source: String,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var showSource by remember(source) { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    val htmlDoc = remember(kind, source, cs.surfaceContainerLow, cs.surfaceContainerHigh, cs.onSurface, cs.onSurfaceVariant, cs.primary, cs.outlineVariant) {
        buildIsolatedPreviewHtml(
            kind = kind,
            source = source,
            bgHex = colorToCssHex(cs.surfaceContainerLow),
            surfaceHex = colorToCssHex(cs.surfaceContainerHigh),
            fgHex = colorToCssHex(cs.onSurface),
            mutedHex = colorToCssHex(cs.onSurfaceVariant),
            accentHex = colorToCssHex(cs.primary),
            borderHex = colorToCssHex(cs.outlineVariant),
        )
    }

    Surface(
        color = cs.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("rich_preview_card_${kind.name.lowercase()}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DisableSelection {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cs.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = title.ifBlank { kind.label },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onSurface,
                            maxLines = 1,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        IconButton(
                            onClick = { showSource = !showSource },
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("rich_preview_toggle_source"),
                        ) {
                            Icon(
                                imageVector = if (showSource) Icons.Outlined.Visibility else Icons.Outlined.Code,
                                contentDescription = if (showSource) "Show preview" else "Show source",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                onCopy(source)
                                copied = true
                            },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                contentDescription = "Copy source",
                                tint = if (copied) cs.primary else cs.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        IconButton(
                            onClick = { expanded = true },
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("rich_preview_expand_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.OpenInFull,
                                contentDescription = "Expand preview",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
            if (showSource) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp)
                        .testTag("rich_preview_source_view"),
                ) {
                    Text(
                        text = source,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = com.hermes.android.ui.theme.HermesMono,
                            lineHeight = 19.sp,
                        ),
                        color = cs.onSurface,
                    )
                }
            } else {
                IsolatedPreviewWebView(
                    html = htmlDoc,
                    allowJs = kind != RichPreviewKind.SVG,
                    height = 240.dp,
                    fallbackLabel = "${kind.label}: ${source.lines().firstOrNull()?.take(60).orEmpty()}",
                )
            }
        }
    }

    if (expanded) {
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                color = cs.background,
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .testTag("rich_preview_fullscreen_dialog"),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(cs.surfaceContainer)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = title.ifBlank { kind.label },
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                        )
                        IconButton(onClick = { expanded = false }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close", tint = cs.onSurface)
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                    IsolatedPreviewWebView(
                        html = htmlDoc,
                        allowJs = kind != RichPreviewKind.SVG,
                        height = Dp.Unspecified,
                        fallbackLabel = source.take(240),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun IsolatedPreviewWebView(
    html: String,
    allowJs: Boolean,
    height: Dp,
    fallbackLabel: String,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val isInspection = LocalInspectionMode.current
    val isRobolectric = remember {
        android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    }
    if (isInspection || isRobolectric) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .then(if (height != Dp.Unspecified) Modifier.heightIn(min = 96.dp, max = height) else Modifier.fillMaxSize())
                .padding(14.dp)
                .testTag("rich_preview_sandbox_placeholder"),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = fallbackLabel,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
        }
        return
    }

    AndroidView(
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                settings.apply {
                    javaScriptEnabled = allowJs
                    javaScriptCanOpenWindowsAutomatically = false
                    allowFileAccess = false
                    allowContentAccess = false
                    domStorageEnabled = false
                    databaseEnabled = false
                    @Suppress("DEPRECATION")
                    setGeolocationEnabled(false)
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        safeBrowsingEnabled = false
                    }
                    loadsImagesAutomatically = false
                    blockNetworkLoads = true
                    blockNetworkImage = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val scheme = request?.url?.scheme?.lowercase().orEmpty()
                        return if (scheme == "data" || scheme == "about") {
                            null
                        } else {
                            WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                        }
                    }
                }
            }
        },
        update = { webView ->
            val desiredKey = Pair(allowJs, html)
            if (webView.settings.javaScriptEnabled != allowJs) {
                webView.settings.javaScriptEnabled = allowJs
            }
            if (webView.tag != desiredKey) {
                webView.tag = desiredKey
                webView.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.webViewClient = WebViewClient()
            webView.loadUrl("about:blank")
            webView.removeAllViews()
            webView.destroy()
        },
        modifier = modifier
            .fillMaxWidth()
            .then(if (height != Dp.Unspecified) Modifier.height(height) else Modifier.fillMaxSize()),
    )
}

internal fun buildIsolatedPreviewHtml(
    kind: RichPreviewKind,
    source: String,
    bgHex: String,
    surfaceHex: String,
    fgHex: String,
    mutedHex: String,
    accentHex: String,
    borderHex: String,
): String {
    val noDnsPrefetch = "<meta http-equiv=\"x-dns-prefetch-control\" content=\"off\">"
    val svgCsp = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:;\">$noDnsPrefetch"
    val scriptCsp = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; img-src data:;\">$noDnsPrefetch"
    val lockDownWebRtc = "<script>try{Object.defineProperty(window,'RTCPeerConnection',{value:undefined,configurable:false});Object.defineProperty(window,'webkitRTCPeerConnection',{value:undefined,configurable:false});}catch(_){}</script>"
    val baseCss = """
        :root {
          --bg: $bgHex; --surface: $surfaceHex; --fg: $fgHex;
          --muted: $mutedHex; --accent: $accentHex; --border: $borderHex;
        }
        * { box-sizing: border-box; }
        body {
          margin: 0; padding: 12px; background: var(--bg); color: var(--fg);
          font-family: -apple-system, Roboto, sans-serif; font-size: 14px; line-height: 1.45;
        }
        svg { max-width: 100%; height: auto; display: block; margin: 0 auto; }
        table { border-collapse: collapse; width: 100%; }
        th, td { border: 1px solid var(--border); padding: 6px 8px; text-align: left; }
        th { background: var(--surface); }
        code, pre { font-family: monospace; background: var(--surface); padding: 2px 5px; border-radius: 6px; }
    """.trimIndent()

    return when (kind) {
        RichPreviewKind.SVG -> """
            <!doctype html><html><head><meta charset="utf-8">$svgCsp<style>$baseCss</style></head>
            <body>$source</body></html>
        """.trimIndent()
        RichPreviewKind.MERMAID -> {
            val safeJsonSource = org.json.JSONObject.quote(source).replace("</", "<\\/")
            """
            <!doctype html><html><head><meta charset="utf-8">$scriptCsp$lockDownWebRtc<style>$baseCss
            .mmd-wrap { overflow-x: auto; }
            .mmd-node rect { fill: var(--surface); stroke: var(--accent); stroke-width: 1.5; rx: 10; }
            .mmd-node text { fill: var(--fg); font-size: 12px; font-family: sans-serif; }
            .mmd-edge path { stroke: var(--muted); stroke-width: 1.5; fill: none; }
            .mmd-edge text { fill: var(--muted); font-size: 11px; }
            </style></head><body>
            <div id="diagram" class="mmd-wrap"></div>
            <script>
            (function(){
              const raw = ($safeJsonSource).trim();
              const lines = raw.split(/\r?\n/).map(l => l.trim()).filter(l => l && !l.startsWith('%%'));
              const edges = [];
              const labels = new Map();
              const order = [];
              const ensure = (id, label) => {
                if (!labels.has(id)) { labels.set(id, label || id); order.push(id); }
                else if (label && labels.get(id) === id) labels.set(id, label);
              };
              const parseNode = (tok) => {
                const m = tok.match(/^([A-Za-z0-9_.-]+)(?:\[(.*?)\]|\((.*?)\)|\{(.*?)\})?$/);
                if (!m) return [tok, tok];
                return [m[1], (m[2] || m[3] || m[4] || m[1]).replace(/^"|"$/g, '')];
              };
              for (const l of lines) {
                const m = l.match(/^(.+?)\s*(?:-->|==>|-.->|--)\s*(?:\|([^|]+)\|\s*)?(.+)$/);
                if (m) {
                  const [a, al] = parseNode(m[1].trim());
                  const [b, bl] = parseNode(m[3].trim());
                  ensure(a, al); ensure(b, bl);
                  edges.push([a, b, (m[2] || '').trim()]);
                }
              }
              const host = document.getElementById('diagram');
              if (!order.length) {
                const pre = document.createElement('pre');
                pre.textContent = raw;
                host.appendChild(pre);
                return;
              }
              const isLR = /^(?:graph|flowchart)\s+(?:LR|RL)/i.test(lines[0] || '');
              const nw = 148, nh = 38, gap = 28;
              const pos = new Map();
              order.forEach((id, idx) => {
                pos.set(id, isLR ? {x: 16 + idx * (nw + gap), y: 24} : {x: 24, y: 16 + idx * (nh + gap)});
              });
              const w = isLR ? 32 + order.length * (nw + gap) : nw + 80;
              const h = isLR ? nh + 64 : 32 + order.length * (nh + gap);
              const NS = 'http://www.w3.org/2000/svg';
              const mk = (tag, attrs) => {
                const el = document.createElementNS(NS, tag);
                if (attrs) { for (const [k, v] of Object.entries(attrs)) el.setAttribute(k, String(v)); }
                return el;
              };
              const svg = mk('svg', { width: w, height: h, viewBox: '0 0 ' + w + ' ' + h });
              const defs = mk('defs');
              const marker = mk('marker', { id: 'arr', viewBox: '0 0 10 10', refX: 9, refY: 5, markerWidth: 6, markerHeight: 6, orient: 'auto-start-reverse' });
              marker.appendChild(mk('path', { d: 'M0,1 L9,5 L0,9 z', fill: '$accentHex' }));
              defs.appendChild(marker);
              svg.appendChild(defs);
              for (const [a, b, elabel] of edges) {
                const p1 = pos.get(a), p2 = pos.get(b);
                const x1 = isLR ? p1.x + nw : p1.x + nw / 2, y1 = isLR ? p1.y + nh / 2 : p1.y + nh;
                const x2 = isLR ? p2.x : p2.x + nw / 2, y2 = isLR ? p2.y + nh / 2 : p2.y;
                const g = mk('g', { class: 'mmd-edge' });
                g.appendChild(mk('path', { d: 'M' + x1 + ',' + y1 + ' L' + x2 + ',' + y2, 'marker-end': 'url(#arr)' }));
                if (elabel) {
                  const t = mk('text', { x: (x1 + x2) / 2 + 4, y: (y1 + y2) / 2 - 4 });
                  t.textContent = elabel;
                  g.appendChild(t);
                }
                svg.appendChild(g);
              }
              for (const id of order) {
                const p = pos.get(id);
                const g = mk('g', { class: 'mmd-node' });
                g.appendChild(mk('rect', { x: p.x, y: p.y, width: nw, height: nh }));
                const t = mk('text', { x: p.x + nw / 2, y: p.y + nh / 2 + 4, 'text-anchor': 'middle' });
                t.textContent = String(labels.get(id) || '').slice(0, 22);
                g.appendChild(t);
                svg.appendChild(g);
              }
              host.replaceChildren(svg);
            })();
            </script></body></html>
            """.trimIndent()
        }
        RichPreviewKind.HTML, RichPreviewKind.PREVIEW -> """
            <!doctype html><html><head><meta charset="utf-8">$scriptCsp$lockDownWebRtc<style>$baseCss</style></head>
            <body>$source</body></html>
        """.trimIndent()
    }
}

private fun colorToCssHex(color: Color): String {
    val rgb = color.toArgb() and 0x00FFFFFF
    return String.format(java.util.Locale.US, "#%06X", rgb)
}
