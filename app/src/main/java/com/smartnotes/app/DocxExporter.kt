package com.smartnotes.app

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.text.Spannable
import android.text.SpannableString
import android.text.style.*
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Hand-builds a real Word .docx file (a .docx is just a zip of XML files).
 * No heavy library needed, which keeps the app small and fast on low-end phones.
 *
 * Supports: bold/italic/underline/strikethrough, font size, text color, highlight,
 * paragraph alignment, bullet/numbered lists, embedded images, and simple tables
 * (tables are written in the editor as lines wrapped between ⟦TABLE⟧ / ⟦/TABLE⟧
 * markers with cells separated by tabs).
 */
object DocxExporter {

    private const val TABLE_START = "⟦TABLE⟧"
    private const val TABLE_END = "⟦/TABLE⟧"

    fun export(context: Context, title: String, text: Spannable, outputStream: OutputStream) {
        val images = mutableListOf<Bitmap>()
        val bodyXml = StringBuilder()

        val fullText = text.toString()
        val lines = fullText.split("\n")

        var charCursor = 0
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val lineStart = charCursor
            val lineEnd = charCursor + line.length
            charCursor = lineEnd + 1 // +1 for the \n we split on

            when {
                line.trim() == TABLE_START -> {
                    val tableLines = mutableListOf<String>()
                    i++
                    while (i < lines.size && lines[i].trim() != TABLE_END) {
                        tableLines.add(lines[i])
                        charCursor += lines[i].length + 1
                        i++
                    }
                    // skip the END marker line itself
                    if (i < lines.size) charCursor += lines[i].length + 1
                    bodyXml.append(buildTableXml(tableLines))
                }
                else -> {
                    bodyXml.append(buildParagraphXml(text, lineStart, lineEnd, images, title.isNotBlank() && i == 0 && false))
                }
            }
            i++
        }

        if (bodyXml.isEmpty()) {
            bodyXml.append("<w:p/>")
        }

        val titleXml = if (title.isNotBlank()) {
            "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:b/><w:sz w:val=\"48\"/></w:rPr><w:t xml:space=\"preserve\">${escape(title)}</w:t></w:r></w:p>"
        } else ""

        writeZip(outputStream, titleXml + bodyXml.toString(), images)
    }

    private fun buildParagraphXml(
        text: Spannable,
        start: Int,
        end: Int,
        images: MutableList<Bitmap>,
        skip: Boolean
    ): String {
        if (skip) return ""
        val p = StringBuilder("<w:p>")

        // Paragraph-level properties: alignment, list style
        val alignSpans = text.getSpans(start, maxOf(start, end), AlignmentSpan.Standard::class.java)
        val bulletSpans = text.getSpans(start, maxOf(start, end), BulletSpan::class.java)
        val numberSpans = text.getSpans(start, maxOf(start, end), ListNumberSpan::class.java)

        val pPr = StringBuilder()
        if (alignSpans.isNotEmpty()) {
            val jc = when (alignSpans[0].alignment) {
                android.text.Layout.Alignment.ALIGN_CENTER -> "center"
                android.text.Layout.Alignment.ALIGN_OPPOSITE -> "end"
                else -> "start"
            }
            pPr.append("<w:jc w:val=\"$jc\"/>")
        }
        if (bulletSpans.isNotEmpty()) {
            pPr.append("<w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"1\"/></w:numPr>")
        } else if (numberSpans.isNotEmpty()) {
            pPr.append("<w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"2\"/></w:numPr>")
        }
        if (pPr.isNotEmpty()) {
            p.append("<w:pPr>").append(pPr).append("</w:pPr>")
        }

        if (end <= start) {
            p.append("</w:p>")
            return p.toString()
        }

        // Walk the text in runs of identical formatting
        var pos = start
        while (pos < end) {
            var runEnd = end
            // Handle embedded images: ImageSpan marks a single character
            val imgSpans = text.getSpans(pos, pos + 1, ImageSpan::class.java)
            if (imgSpans.isNotEmpty()) {
                val bmp = imgSpans[0].drawable.let { d ->
                    val b = Bitmap.createBitmap(d.intrinsicWidth.coerceAtLeast(1), d.intrinsicHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    val c = android.graphics.Canvas(b)
                    d.setBounds(0, 0, c.width, c.height)
                    d.draw(c)
                    b
                }
                images.add(bmp)
                val relId = "rIdImg${images.size}"
                p.append(
                    "<w:r><w:drawing><wp:inline><wp:extent cx=\"2000000\" cy=\"1500000\"/>" +
                    "<wp:docPr id=\"${images.size}\" name=\"img${images.size}\"/>" +
                    "<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">" +
                    "<a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
                    "<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
                    "<pic:nvPicPr><pic:cNvPr id=\"${images.size}\" name=\"img${images.size}\"/><pic:cNvPicPr/></pic:nvPicPr>" +
                    "<pic:blipFill><a:blip r:embed=\"$relId\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
                    "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"2000000\" cy=\"1500000\"/></a:xfrm>" +
                    "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>" +
                    "</a:graphicData></a:graphic></wp:inline></w:drawing></w:r>"
                )
                pos += 1
                continue
            }

            // Find next point where formatting changes
            val styleSpans = text.getSpans(pos, end, StyleSpan::class.java)
            val underline = text.getSpans(pos, pos + 1, UnderlineSpan::class.java).isNotEmpty()
            val strike = text.getSpans(pos, pos + 1, StrikethroughSpan::class.java).isNotEmpty()
            val bold = styleSpans.any { it.style == android.graphics.Typeface.BOLD || it.style == android.graphics.Typeface.BOLD_ITALIC }
            val italic = styleSpans.any { it.style == android.graphics.Typeface.ITALIC || it.style == android.graphics.Typeface.BOLD_ITALIC }
            val colorSpans = text.getSpans(pos, pos + 1, ForegroundColorSpan::class.java)
            val bgSpans = text.getSpans(pos, pos + 1, BackgroundColorSpan::class.java)
            val sizeSpans = text.getSpans(pos, pos + 1, RelativeSizeSpan::class.java)

            // Determine run end = next span boundary
            var next = end
            for (span in text.getSpans(pos, end, Any::class.java)) {
                val spanEnd = text.getSpanEnd(span)
                val spanStart = text.getSpanStart(span)
                if (spanStart in (pos + 1) until next) next = spanStart
                if (spanEnd in (pos + 1) until next) next = spanEnd
            }
            runEnd = next.coerceAtMost(end)
            if (runEnd <= pos) runEnd = pos + 1

            val runText = text.subSequence(pos, runEnd).toString()
            if (runText != "\uFFFC") { // skip the image placeholder character
                val rPr = StringBuilder()
                if (bold) rPr.append("<w:b/>")
                if (italic) rPr.append("<w:i/>")
                if (underline) rPr.append("<w:u w:val=\"single\"/>")
                if (strike) rPr.append("<w:strike/>")
                if (colorSpans.isNotEmpty()) {
                    val hex = String.format("%06X", 0xFFFFFF and colorSpans[0].foregroundColor)
                    rPr.append("<w:color w:val=\"$hex\"/>")
                }
                if (bgSpans.isNotEmpty()) {
                    val hex = String.format("%06X", 0xFFFFFF and bgSpans[0].backgroundColor)
                    rPr.append("<w:highlight w:val=\"yellow\"/><w:shd w:val=\"clear\" w:fill=\"$hex\"/>")
                }
                if (sizeSpans.isNotEmpty()) {
                    val sz = (24 * sizeSpans[0].sizeChange).toInt()
                    rPr.append("<w:sz w:val=\"$sz\"/>")
                }
                p.append("<w:r>")
                if (rPr.isNotEmpty()) p.append("<w:rPr>").append(rPr).append("</w:rPr>")
                p.append("<w:t xml:space=\"preserve\">").append(escape(runText)).append("</w:t>")
                p.append("</w:r>")
            }
            pos = runEnd
        }

        p.append("</w:p>")
        return p.toString()
    }

    private fun buildTableXml(tableLines: List<String>): String {
        val sb = StringBuilder("<w:tbl><w:tblPr><w:tblStyle w:val=\"TableGrid\"/><w:tblW w:w=\"0\" w:type=\"auto\"/></w:tblPr>")
        for (row in tableLines) {
            if (row.isBlank()) continue
            sb.append("<w:tr>")
            for (cell in row.split("\t")) {
                sb.append("<w:tc><w:p><w:r><w:t xml:space=\"preserve\">").append(escape(cell)).append("</w:t></w:r></w:p></w:tc>")
            }
            sb.append("</w:tr>")
        }
        sb.append("</w:tbl>")
        return sb.toString()
    }

    private fun escape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private fun writeZip(outputStream: OutputStream, bodyXml: String, images: List<Bitmap>) {
        ZipOutputStream(outputStream).use { zip ->
            fun entry(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            entry("[Content_Types].xml", CONTENT_TYPES)
            entry("_rels/.rels", RELS)
            entry("word/_rels/document.xml.rels", buildDocumentRels(images.size))
            entry(
                "word/document.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
                "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" " +
                "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
                "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
                "<w:body>$bodyXml<w:sectPr/></w:body></w:document>"
            )
            entry("word/numbering.xml", NUMBERING)
            entry("word/styles.xml", STYLES)

            images.forEachIndexed { index, bmp ->
                zip.putNextEntry(ZipEntry("word/media/image${index + 1}.png"))
                val bos = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.PNG, 90, bos)
                zip.write(bos.toByteArray())
                zip.closeEntry()
            }
        }
    }

    private fun buildDocumentRels(imageCount: Int): String {
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        sb.append("<Relationship Id=\"rIdStyles\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>")
        sb.append("<Relationship Id=\"rIdNumbering\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering\" Target=\"numbering.xml\"/>")
        for (n in 1..imageCount) {
            sb.append("<Relationship Id=\"rIdImg$n\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/image$n.png\"/>")
        }
        sb.append("</Relationships>")
        return sb.toString()
    }

    private val CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="png" ContentType="image/png"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
<Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/>
</Types>"""

    private val RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

    private val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:style w:type="table" w:styleId="TableGrid"><w:name w:val="Table Grid"/>
<w:tblPr><w:tblBorders>
<w:top w:val="single" w:sz="4" w:space="0" w:color="auto"/>
<w:left w:val="single" w:sz="4" w:space="0" w:color="auto"/>
<w:bottom w:val="single" w:sz="4" w:space="0" w:color="auto"/>
<w:right w:val="single" w:sz="4" w:space="0" w:color="auto"/>
<w:insideH w:val="single" w:sz="4" w:space="0" w:color="auto"/>
<w:insideV w:val="single" w:sz="4" w:space="0" w:color="auto"/>
</w:tblBorders></w:tblPr></w:style>
</w:styles>"""

    private val NUMBERING = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:abstractNum w:abstractNumId="1"><w:lvl w:ilvl="0"><w:numFmt w:val="bullet"/><w:lvlText w:val="•"/><w:pPr><w:ind w:left="720" w:hanging="360"/></w:pPr></w:lvl></w:abstractNum>
<w:abstractNum w:abstractNumId="2"><w:lvl w:ilvl="0"><w:numFmt w:val="decimal"/><w:lvlText w:val="%1."/><w:pPr><w:ind w:left="720" w:hanging="360"/></w:pPr></w:lvl></w:abstractNum>
<w:num w:numId="1"><w:abstractNumId w:val="1"/></w:num>
<w:num w:numId="2"><w:abstractNumId w:val="2"/></w:num>
</w:numbering>"""
}
