package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperCodeBackground
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSuccess
import com.example.ui.theme.JasperSurfaceContainer
import com.example.ui.theme.JasperSurfaceContainerHigh
import com.example.ui.theme.JasperSurfaceContainerLow
import com.example.ui.theme.JasperTextMuted
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.JasperWarning
import com.example.ui.theme.RedHatMonoFontFamily
import kotlinx.coroutines.delay

private sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Bullet(val text: String) : MdBlock
    data class Numbered(val number: String, val text: String) : MdBlock
    data class CodeBlock(val language: String, val code: String) : MdBlock
    data class PromptBlock(val title: String, val content: String) : MdBlock
    data class MathBlock(val expression: String) : MdBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MdBlock
    data object Divider : MdBlock
}

@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val blocks = remember(markdown) { parseMarkdown(markdown) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    }
                    Text(
                        text = parseInline(block.text),
                        style = style,
                        color = textColor,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                is MdBlock.Paragraph -> {
                    Text(
                        text = parseInline(block.text),
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor
                    )
                }
                is MdBlock.Quote -> {
                    LiquidGlassSurface(
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .background(JasperPrimary, RoundedCornerShape(2.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = parseInline(block.text),
                                style = MaterialTheme.typography.bodyMedium,
                                color = JasperTextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                is MdBlock.Bullet -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor,
                            modifier = Modifier.padding(start = 4.dp, end = 8.dp)
                        )
                        Text(
                            text = parseInline(block.text),
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                is MdBlock.Numbered -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "${block.number}.",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = textColor,
                            modifier = Modifier.padding(start = 2.dp, end = 8.dp)
                        )
                        Text(
                            text = parseInline(block.text),
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                is MdBlock.CodeBlock -> {
                    MarkdownCodeBlock(language = block.language, code = block.code)
                }
                is MdBlock.PromptBlock -> {
                    PromptBlockCard(title = block.title, content = block.content)
                }
                is MdBlock.MathBlock -> {
                    MarkdownMathBlock(expression = block.expression)
                }
                is MdBlock.Table -> {
                    MarkdownTable(headers = block.headers, rows = block.rows)
                }
                MdBlock.Divider -> {
                    HorizontalDivider(color = JasperOutline, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun PromptBlockCard(title: String, content: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    LiquidGlassSurface(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("prompt_block_card")
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(JasperSurfaceContainerHigh.copy(alpha = 0.72f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = JasperPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = title.ifBlank { "Prompt" },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = JasperTextPrimary
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 40.dp)
                        .clickable {
                            clipboard.setText(AnnotatedString(content))
                            copied = true
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("copy_prompt_button")
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = "Copy prompt",
                        tint = if (copied) JasperSuccess else JasperTextPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (copied) "Copied" else "Copy Prompt",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (copied) JasperSuccess else JasperTextSecondary
                    )
                }
            }
            Text(
                text = content,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                color = JasperTextPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun MarkdownMathBlock(expression: String) {
    val formatted = remember(expression) { formatMathNotation(expression) }
    LiquidGlassSurface(
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("math_block_card")
    ) {
        Text(
            text = formatted,
            fontFamily = RedHatMonoFontFamily,
            fontSize = 14.sp,
            lineHeight = 22.sp,
            color = JasperTextPrimary,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun MarkdownCodeBlock(language: String, code: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val highlighted = remember(code, language) { highlightCode(code) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    JasperGlassCard(
        shape = RoundedCornerShape(12.dp),
        containerColor = JasperCodeBackground,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(JasperSurfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = JasperSurfaceContainerHigh
                ) {
                    Text(
                        text = language.ifBlank { "code" }.lowercase(),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = RedHatMonoFontFamily,
                        color = JasperTextPrimary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clickable {
                            clipboard.setText(AnnotatedString(code))
                            copied = true
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("copy_code_button")
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = "Copy code",
                        tint = if (copied) JasperSuccess else JasperTextPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (copied) "Copied" else "Copy",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (copied) JasperSuccess else JasperTextSecondary
                    )
                }
            }
            Text(
                text = highlighted,
                fontFamily = RedHatMonoFontFamily,
                fontSize = 12.5.sp,
                lineHeight = 18.5.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp)
            )
        }
    }
}

private fun highlightCode(code: String): AnnotatedString {
    val keywordSet = setOf(
        "fun", "val", "var", "class", "object", "interface", "enum", "sealed", "data",
        "if", "else", "when", "for", "while", "return", "import", "package", "private",
        "public", "internal", "suspend", "override", "try", "catch", "finally", "throw",
        "def", "async", "await", "from", "as", "with", "yield", "lambda", "pass", "None",
        "True", "False", "true", "false", "null", "const", "let", "function", "export",
        "struct", "fn", "impl", "match", "pub", "use", "mod", "void", "int", "float",
        "double", "boolean", "String", "switch", "case", "break", "continue", "extends",
        "implements", "new", "this", "super", "echo", "then", "elif", "fi", "done",
        "SELECT", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE", "JOIN", "CREATE", "TABLE"
    )
    return buildAnnotatedString {
        var idx = 0
        while (idx < code.length) {
            when {
                code.startsWith("//", idx) || code.startsWith("#", idx) -> {
                    val end = code.indexOf('\n', idx).let { if (it == -1) code.length else it }
                    withStyle(SpanStyle(color = JasperTextMuted, fontStyle = FontStyle.Italic)) {
                        append(code.substring(idx, end))
                    }
                    idx = end
                }
                code[idx] == '"' || code[idx] == '\'' -> {
                    val quote = code[idx]
                    var end = idx + 1
                    while (end < code.length) {
                        if (code[end] == '\\' && end + 1 < code.length) {
                            end += 2
                            continue
                        }
                        if (code[end] == quote) {
                            end++
                            break
                        }
                        if (code[end] == '\n') break
                        end++
                    }
                    withStyle(SpanStyle(color = JasperSuccess)) {
                        append(code.substring(idx, end))
                    }
                    idx = end
                }
                code[idx].isDigit() -> {
                    var end = idx + 1
                    while (end < code.length && (code[end].isDigit() || code[end] == '.' || code[end] == '_')) {
                        end++
                    }
                    withStyle(SpanStyle(color = JasperWarning)) {
                        append(code.substring(idx, end))
                    }
                    idx = end
                }
                code[idx].isLetter() || code[idx] == '_' -> {
                    var end = idx + 1
                    while (end < code.length && (code[end].isLetterOrDigit() || code[end] == '_')) {
                        end++
                    }
                    val token = code.substring(idx, end)
                    if (token in keywordSet) {
                        withStyle(SpanStyle(color = JasperAccent, fontWeight = FontWeight.SemiBold)) {
                            append(token)
                        }
                    } else {
                        withStyle(SpanStyle(color = JasperTextPrimary)) {
                            append(token)
                        }
                    }
                    idx = end
                }
                else -> {
                    withStyle(SpanStyle(color = JasperTextPrimary)) {
                        append(code[idx])
                    }
                    idx++
                }
            }
        }
    }
}

@Composable
private fun MarkdownTable(headers: List<String>, rows: List<List<String>>) {
    LiquidGlassSurface(
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
    ) {
        Column {
            Row(
                modifier = Modifier
                    .background(JasperSurfaceContainerHigh.copy(alpha = 0.65f))
                    .padding(vertical = 8.dp, horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                headers.forEach { header ->
                    Text(
                        text = parseInline(header),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.width(140.dp)
                    )
                }
            }
            HorizontalDivider(color = JasperOutline)
            rows.forEachIndexed { idx, row ->
                Row(
                    modifier = Modifier.padding(vertical = 7.dp, horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    headers.indices.forEach { colIdx ->
                        Text(
                            text = parseInline(row.getOrElse(colIdx) { "" }),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.width(140.dp)
                        )
                    }
                }
                if (idx < rows.lastIndex) {
                    HorizontalDivider(color = JasperOutline.copy(alpha = 0.7f))
                }
            }
        }
    }
}

private fun parseMarkdown(raw: String): List<MdBlock> {
    val lines = raw.replace("\r\n", "\n").lines()
    val blocks = mutableListOf<MdBlock>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        if (trimmed.isEmpty()) {
            i++
            continue
        }

        // Display math block ($$...$$ or \[...\])
        if (trimmed.startsWith("$$") || trimmed.startsWith("\\[")) {
            val isBracket = trimmed.startsWith("\\[")
            val openLen = 2
            val closeMarker = if (isBracket) "\\]" else "$$"
            val singleLineClose = trimmed.indexOf(closeMarker, openLen)
            if (singleLineClose > openLen) {
                val expr = trimmed.substring(openLen, singleLineClose).trim()
                if (expr.isNotEmpty()) blocks.add(MdBlock.MathBlock(expr))
                i++
                continue
            }
            val exprLines = mutableListOf<String>()
            val firstRest = trimmed.drop(openLen).trim()
            if (firstRest.isNotEmpty()) exprLines.add(firstRest)
            i++
            while (i < lines.size) {
                val cur = lines[i].trim()
                val endIdx = cur.indexOf(closeMarker)
                if (endIdx != -1) {
                    val before = cur.substring(0, endIdx).trim()
                    if (before.isNotEmpty()) exprLines.add(before)
                    i++
                    break
                }
                exprLines.add(cur)
                i++
            }
            val combined = exprLines.joinToString("\n").trim()
            if (combined.isNotEmpty()) blocks.add(MdBlock.MathBlock(combined))
            continue
        }

        // Explicit [PROMPT]...[/PROMPT] container block
        if (trimmed.startsWith("[PROMPT]", ignoreCase = true)) {
            val inlineCloseIdx = trimmed.indexOf("[/PROMPT]", startIndex = 8, ignoreCase = true)
            if (inlineCloseIdx != -1) {
                val promptBody = trimmed.substring(8, inlineCloseIdx).trim()
                if (promptBody.isNotEmpty()) {
                    blocks.add(MdBlock.PromptBlock(title = "Prompt", content = promptBody))
                }
                i++
                continue
            }
            val promptLines = mutableListOf<String>()
            val firstRest = trimmed.substring(8).trim()
            if (firstRest.isNotEmpty()) promptLines.add(firstRest)
            i++
            while (i < lines.size) {
                val cur = lines[i]
                val endIdx = cur.indexOf("[/PROMPT]", ignoreCase = true)
                if (endIdx != -1) {
                    val before = cur.substring(0, endIdx).trimEnd()
                    if (before.isNotEmpty()) promptLines.add(before)
                    i++
                    break
                }
                promptLines.add(cur)
                i++
            }
            val body = promptLines.joinToString("\n").trim()
            if (body.isNotEmpty()) {
                blocks.add(MdBlock.PromptBlock(title = "Prompt", content = body))
            }
            continue
        }

        // Code block or fenced Prompt block
        if (trimmed.startsWith("```")) {
            val lang = trimmed.removePrefix("```").trim()
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                codeLines.add(lines[i])
                i++
            }
            if (i < lines.size) i++
            val joined = codeLines.joinToString("\n")
            if (isPromptFenceLanguage(lang)) {
                val cleanPrompt = joined.trim()
                if (cleanPrompt.isNotEmpty()) {
                    blocks.add(MdBlock.PromptBlock(title = formatPromptBlockTitle(lang), content = cleanPrompt))
                }
            } else {
                blocks.add(MdBlock.CodeBlock(lang, joined))
            }
            continue
        }

        // Table
        if (trimmed.startsWith("|") && i + 1 < lines.size && lines[i + 1].trim().matches(Regex("^\\|?[\\s:\\-|]+\\|?$"))) {
            val headers = splitTableRow(trimmed)
            i += 2
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].trim().startsWith("|")) {
                rows.add(splitTableRow(lines[i].trim()))
                i++
            }
            blocks.add(MdBlock.Table(headers, rows))
            continue
        }

        // Divider
        if (trimmed == "---" || trimmed == "***") {
            blocks.add(MdBlock.Divider)
            i++
            continue
        }

        // Heading
        val headingMatch = Regex("^(#{1,3})\\s+(.+)$").find(trimmed)
        if (headingMatch != null) {
            blocks.add(MdBlock.Heading(headingMatch.groupValues[1].length, headingMatch.groupValues[2]))
            i++
            continue
        }

        // Quote
        if (trimmed.startsWith("> ")) {
            blocks.add(MdBlock.Quote(trimmed.removePrefix("> ").trim()))
            i++
            continue
        }

        // Bullet
        if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ")) {
            blocks.add(MdBlock.Bullet(trimmed.drop(2).trim()))
            i++
            continue
        }

        // Numbered
        val numMatch = Regex("^(\\d+)\\.\\s+(.+)$").find(trimmed)
        if (numMatch != null) {
            blocks.add(MdBlock.Numbered(numMatch.groupValues[1], numMatch.groupValues[2]))
            i++
            continue
        }

        // Paragraph accumulation
        val para = mutableListOf(trimmed)
        i++
        while (i < lines.size) {
            val next = lines[i].trim()
            if (next.isEmpty() || next.startsWith("#") || next.startsWith("```") ||
                next.startsWith("[PROMPT]", ignoreCase = true) ||
                next.startsWith("$$") || next.startsWith("\\[") ||
                next.startsWith("- ") || next.startsWith("* ") || next.startsWith("> ") ||
                next.startsWith("|") || Regex("^\\d+\\.\\s+").containsMatchIn(next)
            ) {
                break
            }
            para.add(next)
            i++
        }
        blocks.add(MdBlock.Paragraph(para.joinToString(" ")))
    }
    return blocks
}

private fun isPromptFenceLanguage(lang: String): Boolean {
    val normalized = lang.trim().lowercase().replace('_', '-')
    return normalized == "prompt" ||
        normalized == "image-prompt" ||
        normalized == "ai-prompt" ||
        normalized == "system-prompt" ||
        normalized == "video-prompt"
}

private fun formatPromptBlockTitle(lang: String): String {
    return when (lang.trim().lowercase().replace('_', '-')) {
        "image-prompt" -> "Image Prompt"
        "system-prompt" -> "System Prompt"
        "video-prompt" -> "Video Prompt"
        else -> "Prompt"
    }
}

private fun splitTableRow(row: String): List<String> =
    row.trim().trim('|').split("|").map { it.trim() }

private fun parseInline(text: String): AnnotatedString = buildAnnotatedString {
    var idx = 0
    while (idx < text.length) {
        when {
            text[idx] == '[' -> {
                val closeBracket = text.indexOf(']', idx + 1)
                if (closeBracket != -1 && closeBracket + 1 < text.length && text[closeBracket + 1] == '(') {
                    val closeParen = text.indexOf(')', closeBracket + 2)
                    if (closeParen != -1) {
                        val label = text.substring(idx + 1, closeBracket)
                        val url = text.substring(closeBracket + 2, closeParen).trim()
                        if (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)) {
                            withLink(
                                LinkAnnotation.Url(
                                    url = url,
                                    styles = TextLinkStyles(
                                        style = SpanStyle(
                                            color = JasperAccent,
                                            textDecoration = TextDecoration.Underline,
                                            fontWeight = FontWeight.Medium
                                        )
                                    )
                                )
                            ) {
                                append(label)
                            }
                            idx = closeParen + 1
                            continue
                        }
                    }
                }
                append(text[idx])
                idx++
            }
            text.startsWith("**", idx) -> {
                val end = text.indexOf("**", idx + 2)
                if (end != -1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(text.substring(idx + 2, end))
                    }
                    idx = end + 2
                } else {
                    append(text[idx])
                    idx++
                }
            }
            text.startsWith("~~", idx) -> {
                val end = text.indexOf("~~", idx + 2)
                if (end != -1) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = JasperTextMuted)) {
                        append(text.substring(idx + 2, end))
                    }
                    idx = end + 2
                } else {
                    append(text[idx])
                    idx++
                }
            }
            text[idx] == '`' -> {
                val end = text.indexOf('`', idx + 1)
                if (end != -1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = RedHatMonoFontFamily,
                            fontSize = 13.sp,
                            background = JasperSurfaceContainer
                        )
                    ) {
                        append(" ${text.substring(idx + 1, end)} ")
                    }
                    idx = end + 1
                } else {
                    append(text[idx])
                    idx++
                }
            }
            text.startsWith("\\(", idx) -> {
                val end = text.indexOf("\\)", idx + 2)
                if (end != -1) {
                    val expr = formatMathNotation(text.substring(idx + 2, end).trim())
                    withStyle(
                        SpanStyle(
                            fontFamily = RedHatMonoFontFamily,
                            fontSize = 13.5.sp,
                            color = JasperTextPrimary,
                            background = JasperSurfaceContainer
                        )
                    ) {
                        append(" $expr ")
                    }
                    idx = end + 2
                } else {
                    append(text[idx])
                    idx++
                }
            }
            text[idx] == '$' && (idx == 0 || text[idx - 1] != '\\') -> {
                val end = text.indexOf('$', idx + 1)
                val inner = if (end > idx + 1) text.substring(idx + 1, end) else ""
                val looksLikeInlineMath = inner.isNotBlank() &&
                    !inner.startsWith(" ") &&
                    !inner.endsWith(" ") &&
                    !inner.contains('\n') &&
                    !inner.all { it.isDigit() || it == ',' || it == '.' } &&
                    (inner.contains('\\') || inner.contains('^') || inner.contains('_') ||
                        inner.contains('=') || inner.contains('+') || inner.contains('-') ||
                        inner.contains('/') || inner.contains('*') || inner.length <= 24)
                if (end != -1 && looksLikeInlineMath) {
                    val formatted = formatMathNotation(inner.trim())
                    withStyle(
                        SpanStyle(
                            fontFamily = RedHatMonoFontFamily,
                            fontSize = 13.5.sp,
                            color = JasperTextPrimary,
                            background = JasperSurfaceContainer
                        )
                    ) {
                        append(" $formatted ")
                    }
                    idx = end + 1
                } else {
                    append(text[idx])
                    idx++
                }
            }
            text[idx] == '_' || text[idx] == '*' -> {
                val marker = text[idx]
                val end = text.indexOf(marker, idx + 1)
                if (end != -1 && end > idx + 1 && text[idx + 1] != ' ') {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(text.substring(idx + 1, end))
                    }
                    idx = end + 1
                } else {
                    append(text[idx])
                    idx++
                }
            }
            else -> {
                append(text[idx])
                idx++
            }
        }
    }
}

fun formatMathNotation(raw: String): String {
    var out = raw.trim()
    // Strip formatting wrappers like \text{...}, \mathrm{...}, \mathbf{...}
    out = out.replace(Regex("\\\\(?:text|mathrm|mathbf|mathit|left|right)\\{([^{}]*)\\}"), "$1")
    out = out.replace(Regex("\\\\(?:left|right)([()\\[\\]|])"), "$1")
    // Convert \frac{a}{b} iteratively for simple nested expressions
    val fracRegex = Regex("\\\\frac\\{([^{}]+)\\}\\{([^{}]+)\\}")
    repeat(3) {
        out = out.replace(fracRegex) { m ->
            val num = m.groupValues[1].trim()
            val den = m.groupValues[2].trim()
            val numWrap = if (num.length > 1 && num.any { it in "+-*/ " }) "($num)" else num
            val denWrap = if (den.length > 1 && den.any { it in "+-*/ " }) "($den)" else den
            "$numWrap/$denWrap"
        }
    }
    // Convert \sqrt{x}
    out = out.replace(Regex("\\\\sqrt\\{([^{}]+)\\}"), "√($1)")
    val symbolMap = listOf(
        "\\Rightarrow" to "⇒",
        "\\rightarrow" to "→",
        "\\to" to "→",
        "\\approx" to "≈",
        "\\neq" to "≠",
        "\\ne" to "≠",
        "\\leq" to "≤",
        "\\le" to "≤",
        "\\geq" to "≥",
        "\\ge" to "≥",
        "\\times" to "×",
        "\\cdot" to "·",
        "\\div" to "÷",
        "\\pm" to "±",
        "\\infty" to "∞",
        "\\sqrt" to "√",
        "\\sum" to "∑",
        "\\prod" to "∏",
        "\\int" to "∫",
        "\\partial" to "∂",
        "\\Delta" to "Δ",
        "\\delta" to "δ",
        "\\alpha" to "α",
        "\\beta" to "β",
        "\\gamma" to "γ",
        "\\theta" to "θ",
        "\\lambda" to "λ",
        "\\sigma" to "σ",
        "\\mu" to "μ",
        "\\omega" to "ω",
        "\\pi" to "π",
        "\\forall" to "∀",
        "\\exists" to "∃",
        "\\in" to "∈",
        "\\degree" to "°"
    )
    symbolMap.forEach { (latex, unicode) ->
        out = out.replace(latex, unicode)
    }
    // Simple superscripts and subscripts
    val supMap = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        'n' to 'ⁿ', 'i' to 'ⁱ', '+' to '⁺', '-' to '⁻'
    )
    out = out.replace(Regex("\\^\\{([0-9ni+-]+)\\}|\\^([0-9ni])")) { m ->
        val chars = m.groupValues[1].ifEmpty { m.groupValues[2] }
        chars.map { supMap[it] ?: it }.joinToString("")
    }
    val subMap = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        'i' to 'ᵢ', 'j' to 'ⱼ', 'n' to 'ₙ', 'k' to 'ₖ'
    )
    out = out.replace(Regex("_\\{([0-9ijnk]+)\\}|_([0-9ijnk])")) { m ->
        val chars = m.groupValues[1].ifEmpty { m.groupValues[2] }
        chars.map { subMap[it] ?: it }.joinToString("")
    }
    return out
}

