package com.example.ledger.data

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 全量备份 Zip：记物 CSV + 账单 CSV + 应用设置 JSON + 清单 */
object FullBackup {
    const val FORMAT = "ledger-full-backup"
    const val MANIFEST = "manifest.json"
    const val BILLS = "bills.csv"
    const val ITEMS = "items.csv"
    const val SETTINGS = "app-settings.json"

    data class Options(
        val includeItems: Boolean = true,
        val includeBills: Boolean = true,
        val includeSettings: Boolean = true,
        val includeImages: Boolean = true
    )

    data class Bundle(
        val createdAt: Long,
        val options: Options,
        val billsCsv: String?,
        val itemsCsv: String?,
        val settingsJson: String?
    ) {
        val hasData: Boolean get() = billsCsv != null || itemsCsv != null || settingsJson != null
        val moduleNames: List<String> get() = buildList {
            if (billsCsv != null) add("账单")
            if (itemsCsv != null) add("记物")
            if (settingsJson != null) add("应用设置")
        }
    }

    fun buildZip(
        options: Options,
        billsCsv: String?,
        itemsCsv: String?,
        settingsJson: String?
    ): ByteArray {
        val manifest = JSONObject().apply {
            put("format", FORMAT)
            put("version", 1)
            put("createdAt", System.currentTimeMillis())
            put("includeBills", options.includeBills)
            put("includeItems", options.includeItems)
            put("includeSettings", options.includeSettings)
            put("includeImages", options.includeImages)
        }.toString()
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            fun write(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            write(MANIFEST, manifest)
            billsCsv?.let { write(BILLS, it) }
            itemsCsv?.let { write(ITEMS, it) }
            settingsJson?.let { write(SETTINGS, it) }
        }
        return bos.toByteArray()
    }

    fun readZip(bytes: ByteArray): Bundle {
        val entries = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                if (!e.isDirectory && entries.size < 32) {
                    val name = e.name.substringAfterLast('/')
                    entries[name] = zis.readBytes().toString(Charsets.UTF_8)
                }
                zis.closeEntry()
                e = zis.nextEntry
            }
        }
        val manifestText = entries[MANIFEST]
            ?: throw IllegalArgumentException("缺少清单文件，不是记账本全量备份 Zip")
        val m = JSONObject(manifestText)
        if (m.optString("format") != FORMAT) {
            throw IllegalArgumentException("不是记账本全量备份文件")
        }
        val opts = Options(
            includeItems = m.optBoolean("includeItems", false),
            includeBills = m.optBoolean("includeBills", false),
            includeSettings = m.optBoolean("includeSettings", false),
            includeImages = m.optBoolean("includeImages", false)
        )
        val bundle = Bundle(
            createdAt = m.optLong("createdAt", 0L),
            options = opts,
            billsCsv = entries[BILLS],
            itemsCsv = entries[ITEMS],
            settingsJson = entries[SETTINGS]
        )
        if (!bundle.hasData) throw IllegalArgumentException("压缩包中没有可恢复的数据")
        return bundle
    }
}
