package com.hermes.android.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermes.android.ui.theme.CodeBackground
import com.hermes.android.ui.theme.CodeComment
import com.hermes.android.ui.theme.CodeFunction
import com.hermes.android.ui.theme.CodeKeyword
import com.hermes.android.ui.theme.CodeNumber
import com.hermes.android.ui.theme.CodeOperator
import com.hermes.android.ui.theme.CodeString
import com.hermes.android.ui.theme.CodeTextColor
import com.hermes.android.ui.theme.CodeType

@Composable
fun CodeBlock(code: String, language: String? = null) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    color = CodeBackground,
                    shape = RoundedCornerShape(8.dp)
                )
        ) {
            // Language label + copy button header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        color = CodeBackground.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (language != null) {
                    Text(
                        text = language,
                        color = CodeComment,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(
                    onClick = {
                        copyToClipboard(context, code)
                        copied = true
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                        contentDescription = if (copied) "Copied" else "Copy code",
                        tint = CodeComment,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Code content with syntax highlighting
            val highlighted = remember(code) { highlightSyntax(code, language) }
            Text(
                text = highlighted,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = CodeTextColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
            )
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("code", text)
    clipboard.setPrimaryClip(clip)
}

/**
 * Simple syntax highlighter using regex.
 * Supports: Kotlin, Java, Python, JavaScript, TypeScript, JSON, XML, HTML, CSS, Shell, SQL, YAML.
 */
private fun highlightSyntax(code: String, language: String?): androidx.compose.ui.text.AnnotatedString {
    return buildAnnotatedString {
        when (language?.lowercase()) {
            "kotlin", "kt" -> highlightKotlin(code)
            "python", "py" -> highlightPython(code)
            "javascript", "js", "typescript", "ts" -> highlightJavaScript(code)
            "json" -> highlightJson(code)
            "java" -> highlightJava(code)
            "xml", "html" -> highlightXml(code)
            "css" -> highlightCss(code)
            "shell", "bash", "sh", "zsh" -> highlightShell(code)
            "sql" -> highlightSql(code)
            "yaml", "yml" -> highlightYaml(code)
            else -> highlightGeneric(code)
        }
    }
}

private fun highlightKotlin(code: String) = highlightGeneric(code, setOf(
    "fun", "val", "var", "class", "object", "interface", "enum", "data",
    "sealed", "abstract", "open", "override", "private", "protected", "public",
    "internal", "import", "package", "if", "else", "when", "for", "while",
    "do", "return", "try", "catch", "finally", "throw", "null", "true",
    "false", "is", "as", "in", "not", "and", "or", "suspend", "companion",
    "init", "constructor", "by", "get", "set", "lateinit", "lazy",
    "override", "infix", "tailrec", "inline", "value", "annotation",
    "typealias", "reified", "crossinline", "noinline"
), setOf(
    "Int", "String", "Boolean", "Long", "Double", "Float", "Short",
    "Byte", "Char", "Unit", "Any", "Nothing", "List", "Map", "Set",
    "MutableList", "MutableMap", "MutableSet", "ArrayList", "HashMap",
    "HashSet", "Array", "ByteArray", "IntArray", "LongArray", "FloatArray",
    "DoubleArray", "BooleanArray", "CharArray", "Result", "Pair", "Triple",
    "Sequence", "Iterable", "Collection", "Throwable", "Exception",
    "RuntimeException"
))

private fun highlightPython(code: String) = highlightGeneric(code, setOf(
    "def", "class", "if", "elif", "else", "for", "while", "try", "except",
    "finally", "with", "as", "import", "from", "return", "yield", "lambda",
    "pass", "break", "continue", "raise", "in", "is", "not", "and", "or",
    "True", "False", "None", "self", "async", "await", "global", "nonlocal",
    "del", "assert", "print"
), setOf(
    "int", "str", "float", "bool", "list", "dict", "tuple", "set",
    "range", "enumerate", "zip", "map", "filter", "len", "type",
    "isinstance", "hasattr", "open", "super", "Exception", "ValueError",
    "TypeError", "KeyError", "IndexError", "AttributeError", "RuntimeError"
))

private fun highlightJavaScript(code: String) = highlightGeneric(code, setOf(
    "function", "class", "const", "let", "var", "if", "else", "for",
    "while", "do", "switch", "case", "break", "continue", "return",
    "try", "catch", "finally", "throw", "new", "this", "super",
    "import", "export", "default", "from", "async", "await", "yield",
    "null", "undefined", "true", "false", "typeof", "instanceof",
    "in", "of", "delete", "void", "with", "debugger", "enum", "implements",
    "interface", "package", "private", "protected", "public", "static"
), setOf(
    "String", "Number", "Boolean", "Object", "Array", "Function",
    "Promise", "Map", "Set", "Date", "RegExp", "Error", "Symbol",
    "console", "Math", "JSON", "parseInt", "parseFloat",
    "ArrayBuffer", "Uint8Array", "Int8Array"
))

private fun highlightJava(code: String) = highlightGeneric(code, setOf(
    "class", "interface", "enum", "extends", "implements", "abstract",
    "final", "static", "public", "private", "protected", "package",
    "import", "if", "else", "for", "while", "do", "switch", "case",
    "break", "continue", "return", "try", "catch", "finally", "throw",
    "throws", "new", "this", "super", "null", "true", "false",
    "void", "synchronized", "volatile", "transient", "strictfp",
    "native", "assert", "default", "instanceof"
), setOf(
    "String", "Integer", "Long", "Double", "Float", "Boolean", "Short",
    "Byte", "Char", "Object", "Class", "System", "Exception",
    "RuntimeException", "IOException", "ArrayList", "HashMap",
    "HashSet", "List", "Map", "Set", "Collection", "Arrays",
    "Collections", "Optional", "Stream", "IntStream", "LongStream",
    "DoubleStream", "Runnable", "Callable", "Thread"
))

private fun highlightJson(code: String) = buildAnnotatedString {
    var i = 0
    val text = code
    while (i < text.length) {
        when {
            text[i] == '"' -> {
                val end = findStringEnd(text, i)
                val content = text.substring(i, end + 1)
                // Check if key (followed by :) or string value
                val afterEnd = text.indexOfFirstNonWhitespace(end + 1)
                val isKey = afterEnd < text.length && text[afterEnd] == ':'
                withStyle(SpanStyle(color = if (isKey) CodeFunction else CodeString)) {
                    append(content)
                }
                i = end + 1
            }
            text[i] == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                val end = text.indexOf('\n', i).let { if (it == -1) text.length else it }
                withStyle(SpanStyle(color = CodeComment)) { append(text.substring(i, end)) }
                i = end
            }
            text[i] == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                val end = text.indexOf("*/", i + 2).let { if (it == -1) text.length else it + 2 }
                withStyle(SpanStyle(color = CodeComment)) { append(text.substring(i, end)) }
                i = end
            }
            text[i].isDigit() || (text[i] == '-' && i + 1 < text.length && text[i + 1].isDigit()) -> {
                val start = i
                while (i < text.length && (text[i].isDigit() || text[i] == '.' || text[i] == '-' || text[i] == 'e' || text[i] == 'E' || text[i] == '+')) i++
                withStyle(SpanStyle(color = CodeNumber)) { append(text.substring(start, i)) }
            }
            text.substring(i).startsWith("true") || text.substring(i).startsWith("false") || text.substring(i).startsWith("null") -> {
                val keywords = arrayOf("true", "false", "null")
                val match = keywords.firstOrNull { text.substring(i).startsWith(it) }
                if (match != null) {
                    withStyle(SpanStyle(color = CodeKeyword)) { append(match) }
                    i += match.length
                } else {
                    append(text[i])
                    i++
                }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}

private fun highlightXml(code: String) = buildAnnotatedString {
    val text = code
    var i = 0
    while (i < text.length) {
        when {
            text[i] == '<' -> {
                if (i + 1 < text.length && text[i + 1] == '/') {
                    withStyle(SpanStyle(color = CodeType)) { append("</") }
                    i += 2
                } else if (i + 1 < text.length && text[i + 1] == '!') {
                    val end = text.indexOf('>', i + 2).let { if (it == -1) text.length else it + 1 }
                    withStyle(SpanStyle(color = CodeComment)) { append(text.substring(i, end)) }
                    i = end
                } else if (i + 1 < text.length && text[i + 1] == '?') {
                    val end = text.indexOf("?>", i + 2).let { if (it == -1) text.length else it + 2 }
                    withStyle(SpanStyle(color = CodeKeyword)) { append(text.substring(i, end)) }
                    i = end
                } else {
                    withStyle(SpanStyle(color = CodeKeyword)) { append("<") }
                    i++
                }
            }
            text[i] == '>' -> {
                withStyle(SpanStyle(color = CodeKeyword)) { append(">") }
                i++
            }
            text[i] == '"' -> {
                val end = findStringEnd(text, i)
                withStyle(SpanStyle(color = CodeString)) { append(text.substring(i, end + 1)) }
                i = end + 1
            }
            text[i] == '=' -> {
                withStyle(SpanStyle(color = CodeOperator)) { append("=") }
                i++
            }
            text[i] == '/' && i + 1 < text.length && text[i + 1] == '>' -> {
                withStyle(SpanStyle(color = CodeKeyword)) { append("/>") }
                i += 2
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}

private fun highlightCss(code: String) = highlightGeneric(code, setOf(
    "import", "media", "keyframes", "font-face", "namespace",
    "charset", "supports", "page", "document"
))

private fun highlightShell(code: String) = highlightGeneric(code, setOf(
    "if", "then", "else", "elif", "fi", "for", "while", "do", "done",
    "case", "esac", "in", "function", "return", "exit", "export",
    "source", "echo", "printf", "read", "set", "unset", "declare",
    "local", "alias", "type", "command", "eval", "exec", "let",
    "test", "true", "false"
))

private fun highlightSql(code: String) = highlightGeneric(code, setOf(
    "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE",
    "SET", "DELETE", "CREATE", "TABLE", "ALTER", "DROP", "INDEX",
    "AND", "OR", "NOT", "IN", "LIKE", "BETWEEN", "IS", "NULL",
    "JOIN", "LEFT", "RIGHT", "INNER", "OUTER", "CROSS", "ON",
    "GROUP", "BY", "ORDER", "ASC", "DESC", "HAVING", "LIMIT",
    "OFFSET", "UNION", "ALL", "DISTINCT", "AS", "CASE", "WHEN",
    "THEN", "ELSE", "END", "EXISTS", "COUNT", "SUM", "AVG",
    "MIN", "MAX", "PRIMARY", "KEY", "FOREIGN", "REFERENCES",
    "CONSTRAINT", "DEFAULT", "CHECK", "UNIQUE", "AUTO_INCREMENT",
    "INT", "VARCHAR", "TEXT", "BOOLEAN", "FLOAT", "DOUBLE",
    "DATE", "TIMESTAMP", "BIGINT", "SMALLINT", "DECIMAL"
))

private fun highlightYaml(code: String) = buildAnnotatedString {
    val lines = code.split("\n")
    lines.forEachIndexed { index, line ->
        val trimmed = line.trimStart()
        when {
            trimmed.startsWith("#") -> {
                withStyle(SpanStyle(color = CodeComment)) { append(line) }
            }
            trimmed.contains(":") -> {
                val colonIdx = line.indexOf(':')
                if (colonIdx > 0) {
                    withStyle(SpanStyle(color = CodeFunction)) {
                        append(line.substring(0, colonIdx))
                    }
                    append(":")
                    // value
                    val afterColon = line.substring(colonIdx + 1)
                    if (afterColon.isNotBlank()) {
                        val valTrimmed = afterColon.trim()
                        when {
                            valTrimmed == "true" || valTrimmed == "false" || valTrimmed == "null" || valTrimmed == "yes" || valTrimmed == "no" ->
                                withStyle(SpanStyle(color = CodeKeyword)) { append(afterColon) }
                            valTrimmed.firstOrNull()?.isDigit() == true || valTrimmed.startsWith("-") ->
                                withStyle(SpanStyle(color = CodeNumber)) { append(afterColon) }
                            valTrimmed.startsWith("\"") || valTrimmed.startsWith("'") ->
                                withStyle(SpanStyle(color = CodeString)) { append(afterColon) }
                            else -> append(afterColon)
                        }
                    }
                } else {
                    append(line)
                }
            }
            trimmed.startsWith("- ") -> {
                val dashIdx = line.indexOf("- ")
                withStyle(SpanStyle(color = CodeOperator)) { append(line.substring(0, dashIdx + 1)) }
                append(line.substring(dashIdx + 1))
            }
            else -> append(line)
        }
        if (index < lines.size - 1) append("\n")
    }
}

private fun highlightGeneric(code: String, keywords: Set<String> = emptySet(), types: Set<String> = emptySet()) = buildAnnotatedString {
    val text = code
    var i = 0
    while (i < text.length) {
        when {
            // String literals (double quoted)
            text[i] == '"' -> {
                val end = findStringEnd(text, i)
                withStyle(SpanStyle(color = CodeString)) { append(text.substring(i, end + 1)) }
                i = end + 1
            }
            // String literals (single quoted)
            text[i] == '\'' -> {
                val end = findSingleQuoteStringEnd(text, i)
                withStyle(SpanStyle(color = CodeString)) { append(text.substring(i, end + 1)) }
                i = end + 1
            }
            // Template string (backtick)
            text[i] == '`' -> {
                val end = findBacktickStringEnd(text, i)
                withStyle(SpanStyle(color = CodeString)) { append(text.substring(i, end + 1)) }
                i = end + 1
            }
            // Single-line comment
            text[i] == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                val end = text.indexOf('\n', i).let { if (it == -1) text.length else it }
                withStyle(SpanStyle(color = CodeComment)) { append(text.substring(i, end)) }
                i = end
            }
            // Multi-line comment
            text[i] == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                val end = text.indexOf("*/", i + 2).let { if (it == -1) text.length else it + 2 }
                withStyle(SpanStyle(color = CodeComment)) { append(text.substring(i, end)) }
                i = end
            }
            // Line comment (#)
            text[i] == '#' -> {
                val end = text.indexOf('\n', i).let { if (it == -1) text.length else it }
                withStyle(SpanStyle(color = CodeComment)) { append(text.substring(i, end)) }
                i = end
            }
            // Numbers
            text[i].isDigit() || (text[i] == '-' && i + 1 < text.length && text[i + 1].isDigit()) -> {
                val start = i
                if (text[i] == '-' || text[i] == '+') i++
                if (i < text.length && text[i] == '0' && i + 1 < text.length && (text[i + 1] == 'x' || text[i + 1] == 'X')) {
                    i += 2
                    while (i < text.length && (text[i].isDigit() || text[i] in 'a'..'f' || text[i] in 'A'..'F')) i++
                } else {
                    while (i < text.length && (text[i].isDigit() || text[i] == '.' || text[i] == 'f' || text[i] == 'F' || text[i] == 'L' || text[i] == 'l' || text[i] == 'e' || text[i] == 'E' || text[i] == '+' || text[i] == '-')) i++
                }
                withStyle(SpanStyle(color = CodeNumber)) { append(text.substring(start, i)) }
            }
            // Identifiers / keywords
            text[i].isLetter() || text[i] == '_' -> {
                val start = i
                while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_')) i++
                val word = text.substring(start, i)
                when {
                    word in keywords -> withStyle(SpanStyle(color = CodeKeyword)) { append(word) }
                    word in types -> withStyle(SpanStyle(color = CodeType)) { append(word) }
                    else -> append(word)
                }
            }
            // Operators
            text[i] in "+-*/%=<>!&|^~?:." -> {
                withStyle(SpanStyle(color = CodeOperator)) { append(text[i]) }
                i++
            }
            // @ annotation
            text[i] == '@' -> {
                val start = i
                while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_' || text[i] == '.')) i++
                withStyle(SpanStyle(color = CodeKeyword)) { append(text.substring(start, i)) }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}

private fun findStringEnd(text: String, start: Int): Int {
    var i = start + 1
    while (i < text.length) {
        if (text[i] == '\\') i += 2
        else if (text[i] == '"') return i
        else i++
    }
    return text.length - 1
}

private fun findSingleQuoteStringEnd(text: String, start: Int): Int {
    var i = start + 1
    while (i < text.length) {
        if (text[i] == '\\') i += 2
        else if (text[i] == '\'') return i
        else i++
    }
    return text.length - 1
}

private fun findBacktickStringEnd(text: String, start: Int): Int {
    var i = start + 1
    while (i < text.length) {
        if (text[i] == '\\') i += 2
        else if (text[i] == '`') return i
        else i++
    }
    return text.length - 1
}

private fun String.indexOfFirstNonWhitespace(start: Int): Int {
    var i = start
    while (i < length && (this[i] == ' ' || this[i] == '\t' || this[i] == '\n' || this[i] == '\r')) i++
    return i
}
