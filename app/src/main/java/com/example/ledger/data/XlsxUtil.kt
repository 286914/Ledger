package com.example.ledger.data

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 轻量 XLSX 读写 —— xlsx 本质是 ZIP 包内的若干 XML。
 * 不引入 Apache POI（体积大），用 Android 内置的 ZipStream + XmlPullParser 处理，
 * 覆盖主流记账应用导出的标准 .xlsx（sharedStrings / inlineStr / 数字单元格）。
 */
object XlsxUtil {

    /** 把 xlsx 字节解析为二维表格（行 -> 单元格文本）。仅读取第一张工作表。 */
    fun parse(bytes: ByteArray): List<List<String>> {
        var shared = emptyList<String>()
        var sheetXml: ByteArray? = null
        val zin = ZipInputStream(ByteArrayInputStream(bytes))
        zin.use {
            var entry: ZipEntry?
            while (true) {
                entry = it.nextEntry ?: break
                val name = entry.name
                when {
                    name == "xl/sharedStrings.xml" -> shared = parseSharedStrings(it.readBytes())
                    name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") && sheetXml == null ->
                        sheetXml = it.readBytes()
                }
            }
        }
        val xml = sheetXml ?: return emptyList()
        return parseSheet(xml, shared)
    }

    /** 解析 sharedStrings.xml：每个 <si> 下所有 <t> 文本拼接 */
    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val result = mutableListOf<String>()
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var event = parser.eventType
        var inSi = false
        var inT = false
        var inRPh = false   // 日文/中文注音注释放进 <rPh>，不是正文，必须跳过否则污染字符串
        val sb = StringBuilder()
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "si" -> { inSi = true; sb.setLength(0); inRPh = false }
                    "rPh" -> inRPh = true
                    "t" -> inT = true
                }
                XmlPullParser.TEXT -> if (inSi && inT && !inRPh) sb.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inT = false
                    "rPh" -> inRPh = false
                    "si" -> { inSi = false; result.add(sb.toString()) }
                }
            }
            event = parser.next()
        }
        return result
    }

    /** 解析工作表：把每个 <c> 按 r 列号放回正确位置；空白单元格补 "" */
    private fun parseSheet(bytes: ByteArray, shared: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var event = parser.eventType
        var cells = mutableListOf<String>()
        var colIndex = 0
        var cellType = ""
        var cellValue = StringBuilder()
        var inValue = false
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "row" -> { cells = mutableListOf(); colIndex = 0 }
                    "c" -> {
                        cellType = parser.getAttributeValue(null, "t") ?: ""
                        val ref = parser.getAttributeValue(null, "r")
                        colIndex = if (ref != null) colFromRef(ref) else colIndex
                        cellValue.setLength(0)
                        inValue = false
                        // 占位到当前列
                        while (cells.size <= colIndex) cells.add("")
                    }
                    "v", "t" -> { inValue = true }
                }
                XmlPullParser.TEXT -> if (inValue) cellValue.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "v", "t" -> inValue = false
                    "c" -> {
                        val raw = cellValue.toString()
                        val value = when (cellType) {
                            "s" -> raw.toIntOrNull()?.let { shared.getOrNull(it) ?: "" } ?: ""
                            else -> raw // inlineStr / 数字 / str 都直接取文本
                        }
                        while (cells.size <= colIndex) cells.add("")
                        cells[colIndex] = value
                        colIndex++
                    }
                    "row" -> {
                        if (cells.any { it.isNotBlank() }) rows.add(cells.toList())
                        cells = mutableListOf(); colIndex = 0
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    /** "A1" -> 0, "C12" -> 2 */
    private fun colFromRef(ref: String): Int {
        var col = 0
        for (ch in ref) {
            if (!ch.isLetter()) break
            col = col * 26 + (ch.uppercaseChar().code - 'A'.code + 1)
        }
        return (col - 1).coerceAtLeast(0)
    }

    private fun colToRef(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.insert(0, ('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    /** 生成最小合法 xlsx 字节：一张工作表，单元格用 inlineStr（免 sharedStrings） */
    fun build(rows: List<List<String>>, sheetName: String = "账单"): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(path: String, content: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", CONTENT_TYPES)
            put("_rels/.rels", ROOT_RELS)
            put("xl/workbook.xml", workbookXml(sheetName))
            put("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", sheetXml(rows))
        }
        return out.toByteArray()
    }

    private fun sheetXml(rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
        sb.append("<sheetData>")
        rows.forEachIndexed { r, cells ->
            sb.append("<row r=\"").append(r + 1).append("\">")
            cells.forEachIndexed { c, value ->
                val ref = colToRef(c) + (r + 1)
                // 纯数字按数字单元格写入，方便 Excel 排序/求和；其余按字符串
                if (value.matches(Regex("-?\\d+(\\.\\d+)?"))) {
                    sb.append("<c r=\"").append(ref).append("\"><v>").append(escapeXml(value)).append("</v></c>")
                } else {
                    sb.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                        .append(escapeXml(value)).append("</t></is></c>")
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun workbookXml(name: String) =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
            "<sheets><sheet name=\"${escapeXml(name)}\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"

    private fun escapeXml(s: String) = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    private const val CONTENT_TYPES =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
            "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
            "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
            "</Types>"

    private const val ROOT_RELS =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
            "</Relationships>"

    private const val WORKBOOK_RELS =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
            "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>" +
            "</Relationships>"

    private const val STYLES =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
            "<fonts count=\"1\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
            "<fills count=\"1\"><fill><patternFill patternType=\"none\"/></fill></fills>" +
            "<borders count=\"1\"><border/></borders>" +
            "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
            "<cellXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/></cellXfs>" +
            "</styleSheet>"
}
