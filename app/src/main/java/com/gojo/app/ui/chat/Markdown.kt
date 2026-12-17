package com.gojo.app.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Small, dependency-free Markdown renderer: headings, lists, quotes, rules, fenced code, inline styles. */
private sealed interface Block {
    data class Para(val text: String) : Block
    data class Heading(val level: Int, val text: String) : Block
    data class Item(val marker: String, val text: String, val indent: Int) : Block
    data class Quote(val text: String) : Block
    data class Code(val lang: String, val code: String) : Block
    data object Rule : Block
}

private val headingRe = Regex("^(#{1,6})\\s+(.*)$")
private val bulletRe = Regex("^(\\s*)[-*+]\\s+(.*)$")
private val numberedRe = Regex("^(\\s*)(\\d+)[.)]\\s+(.*)$")
private val ruleRe = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")

private fun isBlockStart(line: String): Boolean {
    val t = line.trimStart()
    return t.startsWith("```") || headingRe.matches(line) || bulletRe.matches(line) ||
        numberedRe.matches(line) || t.startsWith(">") || ruleRe.matches(line)
}

private fun parseBlocks(text: String): List<Block> {
    val lines = text.split("\n")
    val out = mutableListOf<Block>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trimStart()
        when {
            trimmed.startsWith("```") -> {
                val lang = trimmed.removePrefix("```").trim()
                val code = mutableListOf<String>()
                i++
                // An unclosed fence (still streaming) renders as code until the end.
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    code += lines[i]
                    i++
                }
                i++ // skip closing fence
                out += Block.Code(lang, code.joinToString("\n"))
            }
            line.isBlank() -> i++
            ruleRe.matches(line) -> { out += Block.Rule; i++ }
            headingRe.matches(line) -> {
                val m = headingRe.find(line)!!
                out += Block.Heading(m.groupValues[1].length, m.groupValues[2].trim())
                i++
            }
            bulletRe.matches(line) -> {
                val m = bulletRe.find(line)!!
                out += Block.Item("•", m.groupValues[2], m.groupValues[1].length / 2)
                i++
            }
            numberedRe.matches(line) -> {
                val m = numberedRe.find(line)!!
                out += Block.Item("${m.groupValues[2]}.", m.groupValues[3], m.groupValues[1].length / 2)
                i++
            }
            trimmed.startsWith(">") -> {
                val quote = mutableListOf<String>()
                while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                    quote += lines[i].trimStart().removePrefix(">").trim()
                    i++
                }
                out += Block.Quote(quote.joinToString("\n"))
            }
            else -> {
                val para = mutableListOf(line)
                i++
                while (i < lines.size && lines[i].isNotBlank() && !isBlockStart(lines[i])) {
                    para += lines[i]
                    i++
                }
                out += Block.Para(para.joinToString("\n"))
            }
        }
    }
    return out
}

private val linkRe = Regex("\\[([^\\]]+)]\\(([^)\\s]+)\\)")

private fun inlineStyled(text: String, codeBg: androidx.compose.ui.graphics.Color): AnnotatedString =
    buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(inlineStyled(text.substring(i + 2, end), codeBg))
                        }
                        i = end + 2
                    } else { append("**"); i += 2 }
                }
                c == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1) {
                        withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else { append(c); i++ }
                }
                c == '*' && i + 1 < text.length && text[i + 1] != ' ' -> {
                    val end = text.indexOf('*', i + 1)
                    if (end > i + 1) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(inlineStyled(text.substring(i + 1, end), codeBg))
                        }
                        i = end + 1
                    } else { append(c); i++ }
                }
                c == '[' -> {
                    val m = linkRe.find(text, i)
                    if (m != null && m.range.first == i) {
                        withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) {
                            append(m.groupValues[1])
                        }
                        i = m.range.last + 1
                    } else { append(c); i++ }
                }
                else -> { append(c); i++ }
            }
        }
    }

@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { parseBlocks(text) }
    val codeBg = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is Block.Para -> Text(inlineStyled(block.text, codeBg), style = MaterialTheme.typography.bodyLarge)
                is Block.Heading -> Text(
                    inlineStyled(block.text, codeBg),
                    style = TextStyle(
                        fontWeight = FontWeight.Bold,
                        fontSize = when (block.level) { 1 -> 22.sp; 2 -> 20.sp; 3 -> 18.sp; else -> 16.sp },
                    ),
                )
                is Block.Item -> Row(Modifier.padding(start = (block.indent * 16).dp)) {
                    Text(block.marker, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.width(8.dp))
                    Text(inlineStyled(block.text, codeBg), style = MaterialTheme.typography.bodyLarge)
                }
                is Block.Quote -> Row {
                    Box(
                        Modifier.width(3.dp).height(20.dp).background(MaterialTheme.colorScheme.outline)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        inlineStyled(block.text, codeBg),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is Block.Code -> CodeBlock(block.lang, block.code)
                Block.Rule -> HorizontalDivider()
            }
        }
    }
}

@Composable
fun CodeBlock(lang: String, code: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) { delay(1500); copied = false }
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(
                    lang.ifBlank { "code" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(code))
                    copied = true
                }) { Text(if (copied) "Copied" else "Copy") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Text(
                code,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                softWrap = false,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp),
            )
        }
    }
}
