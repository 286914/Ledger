package com.example.ledger.data

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 记账本 CSV 备份格式（UTF-8 with BOM，Excel 双击可直接正确显示中文）。
 *
 * v3 文件结构：
 *   # Ledger Backup v3
 *   [BOOKS]        id,name,icon,colorHex,builtIn,sortOrder
 *   [CATEGORIES]   id,name,type,colorHex,icon,builtIn,sortOrder,parentId
 *   [RECORDS]      id,amount,type,categoryId,note,timestamp,dateDisplay,bookId,source
 *   [ATTACHMENTS]  recordId,fileName,base64      ← 仅"包含附件图片"导出时存在
 *
 * - v1/v2 备份无 BOOKS / parentId / ATTACHMENTS 段，导入时全部按默认值兼容。
 * - 附件以 base64 内嵌，仍是一个纯文本 CSV 文件，WebDAV 上传/下载与列表逻辑无需改动。
 * - dateDisplay 仅供人/Excel 阅读，导入时忽略，一律以 timestamp(ms) 为准。
 */
object CsvUtil {
    private const val MAGIC = "# Ledger Backup v3"
    private const val MAGIC_V1 = "# Ledger Backup v1"
    private const val MAGIC_V2 = "# Ledger Backup v2"
    /** 记物专用备份文件头：与账单备份区分，避免两类数据混在一份文件里 */
    private const val MAGIC_ITEM = "# Ledger Items Backup v1"
    private const val SEC_BOOK = "[BOOKS]"
    private const val SEC_CAT = "[CATEGORIES]"
    private const val SEC_REC = "[RECORDS]"
    private const val SEC_ATT = "[ATTACHMENTS]"
    private const val SEC_ITEM_CAT = "[ITEM_CATEGORIES]"
    private const val SEC_ITEM = "[ITEMS]"
    private const val SEC_ACCOUNT = "[ACCOUNTS]"
    private const val SEC_TRANSFER = "[TRANSFERS]"
    private const val SEC_ADJUST = "[BALANCE_ADJUSTMENTS]"
    private const val BOM = '\uFEFF'
    private val DISPLAY_FMT = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)

    private fun parseFlag(s: String?): Boolean = when (s?.trim()?.lowercase(Locale.ROOT)) {
        "1", "true", "yes" -> true
        else -> false
    }

    /** 一条附件的备份数据：fileName 为不含路径的文件名，base64 为 JPEG 原始字节编码 */
    data class AttachmentBackup(val recordId: Long, val fileName: String, val base64: String)

    /** 一条物品的备份数据：imageFile 为图片文件名（无图则空），base64 为图片原始字节编码 */
    data class ItemBackup(
        val item: ItemEntity,
        val imageFile: String = "",
        val base64: String = "",
        val extraFees: List<ItemExtraFeeEntity> = emptyList()
    )

    /** 额外费用明细序列化为 JSON 放在备份行末尾，兼容旧备份（无该列） */
    private fun encodeExtraFees(fees: List<ItemExtraFeeEntity>): String {
        if (fees.isEmpty()) return ""
        val arr = org.json.JSONArray()
        fees.forEach { f ->
            arr.put(org.json.JSONObject()
                .put("description", f.description)
                .put("amount", f.amount)
                .put("type", f.type)
                .put("date", f.date)
                .put("countInDailyCost", f.countInDailyCost))
        }
        return arr.toString()
    }

    private fun decodeExtraFees(raw: String?): List<ItemExtraFeeEntity> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                ItemExtraFeeEntity(
                    itemId = 0L,
                    description = o.optString("description", ""),
                    amount = o.optDouble("amount", 0.0),
                    type = o.optString("type", "其他").ifBlank { "其他" },
                    date = o.optLong("date", 0L),
                    countInDailyCost = o.optBoolean("countInDailyCost", true)
                )
            }
        }.getOrDefault(emptyList())
    }

    data class BackupData(
        val categories: List<Category>,
        val records: List<RecordEntity>,
        val books: List<LedgerBook> = emptyList(),
        val attachments: List<AttachmentBackup> = emptyList(),
        val itemCategories: List<ItemCategory> = emptyList(),
        val items: List<ItemBackup> = emptyList(),
        val accounts: List<AccountEntity> = emptyList(),
        val transfers: List<TransferEntity> = emptyList(),
        val adjustments: List<BalanceAdjustment> = emptyList()
    )

    data class ParseResult(
        val data: BackupData,
        val categoryErrors: Int = 0,
        val recordErrors: Int = 0,
        val attachmentErrors: Int = 0
    )

    fun serialize(
        categories: List<Category>,
        records: List<RecordEntity>,
        books: List<LedgerBook> = emptyList(),
        attachments: List<AttachmentBackup> = emptyList(),
        itemCategories: List<ItemCategory> = emptyList(),
        items: List<ItemBackup> = emptyList(),
        accounts: List<AccountEntity> = emptyList(),
        transfers: List<TransferEntity> = emptyList(),
        adjustments: List<BalanceAdjustment> = emptyList()
    ): String {
        val sb = StringBuilder()
        sb.append(MAGIC).append('\n')
        if (books.isNotEmpty()) {
            sb.append(SEC_BOOK).append('\n')
            sb.append("id,name,icon,colorHex,builtIn,sortOrder").append('\n')
            books.forEach { b ->
                sb.append(row(
                    b.id.toString(), b.name, b.icon, b.colorHex,
                    b.builtIn.toString(), b.sortOrder.toString()
                )).append('\n')
            }
        }
        sb.append(SEC_CAT).append('\n')
        sb.append("id,name,type,colorHex,icon,builtIn,sortOrder,parentId").append('\n')
        categories.forEach { c ->
            sb.append(row(
                c.id.toString(), c.name, c.type.toString(), c.colorHex,
                c.icon, c.builtIn.toString(), c.sortOrder.toString(), c.parentId.toString()
            )).append('\n')
        }
        sb.append(SEC_REC).append('\n')
        sb.append("id,amount,type,categoryId,note,timestamp,dateDisplay,bookId,source,itemId,tags,accountId,excludeFromStats,excludeFromBudget").append('\n')
        records.forEach { r ->
            val display = synchronized(DISPLAY_FMT) { DISPLAY_FMT.format(java.util.Date(r.timestamp)) }
            sb.append(row(
                r.id.toString(), trimAmount(r.amount), r.type.toString(),
                r.categoryId.toString(), r.note, r.timestamp.toString(), display,
                r.bookId.toString(), r.source.toString(), r.itemId.toString(),
                r.tags, r.accountId.toString(),
                if (r.excludeFromStats) "1" else "0", if (r.excludeFromBudget) "1" else "0"
            )).append('\n')
        }
        // 附件段放在最后：旧版 App 解析时遇到未知 section 会停在 RECORDS，安全忽略
        if (attachments.isNotEmpty()) {
            sb.append(SEC_ATT).append('\n')
            sb.append("recordId,fileName,base64").append('\n')
            attachments.forEach { a ->
                sb.append(row(a.recordId.toString(), a.fileName, a.base64)).append('\n')
            }
        }
        // 记物段：放在最后，旧版 App 遇到未知 section 会忽略
        if (itemCategories.isNotEmpty()) {
            sb.append(SEC_ITEM_CAT).append('\n')
            sb.append("id,name,colorHex,icon,builtIn,sortOrder,parentId").append('\n')
            itemCategories.forEach { c ->
                sb.append(row(
                    c.id.toString(), c.name, c.colorHex, c.icon,
                    c.builtIn.toString(), c.sortOrder.toString(), c.parentId.toString()
                )).append('\n')
            }
        }
        if (items.isNotEmpty()) {
            sb.append(SEC_ITEM).append('\n')
            sb.append("id,name,categoryId,imageFile,imageBase64,price,purchaseDate,location,quantity,status,note,bookId,createdAt,shelfLifeDays,extraCost,countInDailyCost,remindEnabled,remindDaysBefore,recordId,validityType,validityAmount,validityUnit,fixedExpiryDate,extraFees").append('\n')
            items.forEach { b ->
                val i = b.item
                sb.append(row(
                    i.id.toString(), i.name, i.categoryId.toString(), b.imageFile, b.base64,
                    trimAmount(i.price), i.purchaseDate.toString(), i.location,
                    i.quantity.toString(), i.status.toString(), i.note,
                    i.bookId.toString(), i.createdAt.toString(),
                    i.shelfLifeDays.toString(), trimAmount(i.extraCost),
                    i.countInDailyCost.toString(), i.remindEnabled.toString(), i.remindDaysBefore.toString(),
                    i.recordId.toString(), i.validityType.toString(), i.validityAmount.toString(),
                    i.validityUnit.toString(), i.fixedExpiryDate.toString(), encodeExtraFees(b.extraFees)
                )).append('\n')
            }
        }
        appendAssetSections(sb, accounts, transfers, adjustments)
        return BOM + sb.toString()
    }

    /** 备份类型：账单 / 记物 / 未知 */
    enum class BackupKind { BILLS, ITEMS, UNKNOWN }

    /** 根据文件头判断备份类型；兼容旧版全量备份（含账单段且文件头为 Ledger Backup）。 */
    fun detectKind(text: String): BackupKind {
        val head = text.removePrefix(BOM.toString())
            .lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return BackupKind.UNKNOWN
        return when {
            head.equals(MAGIC_ITEM, ignoreCase = true) -> BackupKind.ITEMS
            head.equals(MAGIC, ignoreCase = true) ||
                head.equals(MAGIC_V1, ignoreCase = true) ||
                head.equals(MAGIC_V2, ignoreCase = true) -> BackupKind.BILLS
            else -> BackupKind.UNKNOWN
        }
    }

    /** 账单专用备份：文件头 + 账本/分类/账单/附件段，不含任何记物数据。 */
    fun serializeBills(
        categories: List<Category>,
        records: List<RecordEntity>,
        books: List<LedgerBook>,
        attachments: List<AttachmentBackup>,
        accounts: List<AccountEntity> = emptyList(),
        transfers: List<TransferEntity> = emptyList(),
        adjustments: List<BalanceAdjustment> = emptyList()
    ): String {
        val sb = StringBuilder()
        sb.append(MAGIC).append('\n')
        if (books.isNotEmpty()) {
            sb.append(SEC_BOOK).append('\n')
            sb.append("id,name,icon,colorHex,builtIn,sortOrder").append('\n')
            books.forEach { b ->
                sb.append(row(
                    b.id.toString(), b.name, b.icon, b.colorHex,
                    b.builtIn.toString(), b.sortOrder.toString()
                )).append('\n')
            }
        }
        sb.append(SEC_CAT).append('\n')
        sb.append("id,name,type,colorHex,icon,builtIn,sortOrder,parentId").append('\n')
        categories.forEach { c ->
            sb.append(row(
                c.id.toString(), c.name, c.type.toString(), c.colorHex,
                c.icon, c.builtIn.toString(), c.sortOrder.toString(), c.parentId.toString()
            )).append('\n')
        }
        sb.append(SEC_REC).append('\n')
        sb.append("id,amount,type,categoryId,note,timestamp,dateDisplay,bookId,source,itemId,tags,accountId,excludeFromStats,excludeFromBudget").append('\n')
        records.forEach { r ->
            val display = synchronized(DISPLAY_FMT) { DISPLAY_FMT.format(java.util.Date(r.timestamp)) }
            sb.append(row(
                r.id.toString(), trimAmount(r.amount), r.type.toString(),
                r.categoryId.toString(), r.note, r.timestamp.toString(), display,
                r.bookId.toString(), r.source.toString(), r.itemId.toString(),
                r.tags, r.accountId.toString(),
                if (r.excludeFromStats) "1" else "0", if (r.excludeFromBudget) "1" else "0"
            )).append('\n')
        }
        if (attachments.isNotEmpty()) {
            sb.append(SEC_ATT).append('\n')
            sb.append("recordId,fileName,base64").append('\n')
            attachments.forEach { a ->
                sb.append(row(a.recordId.toString(), a.fileName, a.base64)).append('\n')
            }
        }
        appendAssetSections(sb, accounts, transfers, adjustments)
        return BOM + sb.toString()
    }

    /** 记物专用备份：专用文件头 + 账本/物品分类/物品段，不含任何账单数据。 */
    fun serializeItems(
        books: List<LedgerBook>,
        itemCategories: List<ItemCategory>,
        items: List<ItemBackup>
    ): String {
        val sb = StringBuilder()
        sb.append(MAGIC_ITEM).append('\n')
        if (books.isNotEmpty()) {
            sb.append(SEC_BOOK).append('\n')
            sb.append("id,name,icon,colorHex,builtIn,sortOrder").append('\n')
            books.forEach { b ->
                sb.append(row(
                    b.id.toString(), b.name, b.icon, b.colorHex,
                    b.builtIn.toString(), b.sortOrder.toString()
                )).append('\n')
            }
        }
        sb.append(SEC_ITEM_CAT).append('\n')
        sb.append("id,name,colorHex,icon,builtIn,sortOrder,parentId").append('\n')
        itemCategories.forEach { c ->
            sb.append(row(
                c.id.toString(), c.name, c.colorHex, c.icon,
                c.builtIn.toString(), c.sortOrder.toString(), c.parentId.toString()
            )).append('\n')
        }
        sb.append(SEC_ITEM).append('\n')
        sb.append("id,name,categoryId,imageFile,imageBase64,price,purchaseDate,location,quantity,status,note,bookId,createdAt,shelfLifeDays,extraCost,countInDailyCost,remindEnabled,remindDaysBefore,recordId,validityType,validityAmount,validityUnit,fixedExpiryDate,extraFees").append('\n')
        items.forEach { b ->
            val i = b.item
            sb.append(row(
                i.id.toString(), i.name, i.categoryId.toString(), b.imageFile, b.base64,
                trimAmount(i.price), i.purchaseDate.toString(), i.location,
                i.quantity.toString(), i.status.toString(), i.note,
                i.bookId.toString(), i.createdAt.toString(),
                i.shelfLifeDays.toString(), trimAmount(i.extraCost),
                i.countInDailyCost.toString(), i.remindEnabled.toString(), i.remindDaysBefore.toString(),
                i.recordId.toString(), i.validityType.toString(), i.validityAmount.toString(),
                i.validityUnit.toString(), i.fixedExpiryDate.toString(), encodeExtraFees(b.extraFees)
            )).append('\n')
        }
        return BOM + sb.toString()
    }

    /** 账户 / 转账 / 余额调整段：放在备份末尾，旧版 App 解析时安全忽略 */
    private fun appendAssetSections(
        sb: StringBuilder,
        accounts: List<AccountEntity>,
        transfers: List<TransferEntity>,
        adjustments: List<BalanceAdjustment>
    ) {
        if (accounts.isNotEmpty()) {
            sb.append(SEC_ACCOUNT).append('\n')
            sb.append("id,name,type,kind,initialBalance,icon,colorHex,sortOrder,hidden,builtIn,createdAt").append('\n')
            accounts.forEach { a ->
                sb.append(row(
                    a.id.toString(), a.name, a.type.toString(), a.kind.toString(),
                    trimAmount(a.initialBalance), a.icon, a.colorHex,
                    a.sortOrder.toString(), a.hidden.toString(), a.builtIn.toString(), a.createdAt.toString()
                )).append('\n')
            }
        }
        if (transfers.isNotEmpty()) {
            sb.append(SEC_TRANSFER).append('\n')
            sb.append("id,fromAccountId,toAccountId,amount,timestamp,note,bookId,createdAt").append('\n')
            transfers.forEach { t ->
                sb.append(row(
                    t.id.toString(), t.fromAccountId.toString(), t.toAccountId.toString(),
                    trimAmount(t.amount), t.timestamp.toString(), t.note,
                    t.bookId.toString(), t.createdAt.toString()
                )).append('\n')
            }
        }
        if (adjustments.isNotEmpty()) {
            sb.append(SEC_ADJUST).append('\n')
            sb.append("id,accountId,delta,timestamp,note,createdAt").append('\n')
            adjustments.forEach { a ->
                sb.append(row(
                    a.id.toString(), a.accountId.toString(), trimAmount(a.delta),
                    a.timestamp.toString(), a.note, a.createdAt.toString()
                )).append('\n')
            }
        }
    }

    /** 把完整 CSV 文本解析成备份数据；统计解析失败的行数，便于导入后提示用户。 */
    fun parse(text: String): ParseResult {
        val content = text.removePrefix(BOM.toString())
        val rows = parseRows(content)
        var section = 0 // 0=未知 1=账本 2=分类 3=账单 4=附件 5=物品分类 6=物品 7=账户 8=转账 9=余额调整
        var catErrors = 0
        var recErrors = 0
        var attErrors = 0
        var itemErrors = 0
        val cats = mutableListOf<Category>()
        val recs = mutableListOf<RecordEntity>()
        val books = mutableListOf<LedgerBook>()
        val atts = mutableListOf<AttachmentBackup>()
        val itemCats = mutableListOf<ItemCategory>()
        val items = mutableListOf<ItemBackup>()
        val accounts = mutableListOf<AccountEntity>()
        val transfers = mutableListOf<TransferEntity>()
        val adjustments = mutableListOf<BalanceAdjustment>()

        for (cells in rows) {
            if (cells.isEmpty()) continue
            val first = cells[0].trim()
            when {
                first.equals(MAGIC, ignoreCase = true) ||
                    first.equals(MAGIC_V2, ignoreCase = true) ||
                    first.equals(MAGIC_V1, ignoreCase = true) ||
                    first.equals(MAGIC_ITEM, ignoreCase = true) -> section = 0
                first.equals(SEC_BOOK, ignoreCase = true) -> { section = 1; continue }
                first.equals(SEC_CAT, ignoreCase = true) -> { section = 2; continue }
                first.equals(SEC_REC, ignoreCase = true) -> { section = 3; continue }
                first.equals(SEC_ATT, ignoreCase = true) -> { section = 4; continue }
                first.equals(SEC_ITEM_CAT, ignoreCase = true) -> { section = 5; continue }
                first.equals(SEC_ITEM, ignoreCase = true) -> { section = 6; continue }
                first.equals(SEC_ACCOUNT, ignoreCase = true) -> { section = 7; continue }
                first.equals(SEC_TRANSFER, ignoreCase = true) -> { section = 8; continue }
                first.equals(SEC_ADJUST, ignoreCase = true) -> { section = 9; continue }
                section == 0 -> continue
            }
            if (first.equals("id", ignoreCase = true) ||
                first.equals("recordId", ignoreCase = true)) continue

            when (section) {
                1 -> parseBook(cells)?.let { books.add(it) }
                2 -> parseCategory(cells)?.let { cats.add(it) } ?: catErrors++
                3 -> parseRecord(cells)?.let { recs.add(it) } ?: recErrors++
                4 -> parseAttachment(cells)?.let { atts.add(it) } ?: attErrors++
                5 -> parseItemCategory(cells)?.let { itemCats.add(it) } ?: itemErrors++
                6 -> parseItem(cells)?.let { items.add(it) } ?: itemErrors++
                7 -> parseAccount(cells)?.let { accounts.add(it) }
                8 -> parseTransfer(cells)?.let { transfers.add(it) }
                9 -> parseAdjustment(cells)?.let { adjustments.add(it) }
            }
        }
        return ParseResult(
            BackupData(cats, recs, books, atts, itemCats, items, accounts, transfers, adjustments),
            catErrors, recErrors, attErrors
        )
    }

    private fun parseBook(c: List<String>): LedgerBook? {
        if (c.size < 6) return null
        return runCatching {
            LedgerBook(
                id = c[0].trim().toLongOrNull() ?: 0L,
                name = c[1].trim().ifEmpty { return null },
                icon = c.getOrNull(2)?.ifBlank { "📒" } ?: "📒",
                colorHex = c.getOrNull(3)?.ifBlank { "#4CAF50" } ?: "#4CAF50",
                builtIn = c[4].trim().equals("true", ignoreCase = true),
                sortOrder = c[5].trim().toIntOrNull() ?: 0
            )
        }.getOrNull()
    }

    private fun parseCategory(c: List<String>): Category? {
        if (c.size < 7) return null
        return runCatching {
            val type = c[2].trim().toInt()
            if (type != 0 && type != 1) return null
            Category(
                id = c[0].trim().toLongOrNull() ?: 0L,
                name = c[1].trim().ifEmpty { return null },
                type = type,
                colorHex = c[3].trim().ifEmpty { "#9E9E9E" },
                icon = c[4],
                builtIn = c[5].trim().equals("true", ignoreCase = true),
                sortOrder = c[6].trim().toIntOrNull() ?: 0,
                parentId = c.getOrNull(7)?.trim()?.toLongOrNull() ?: 0L
            )
        }.getOrNull()
    }

    private fun parseRecord(c: List<String>): RecordEntity? {
        if (c.size < 6) return null
        return runCatching {
            val amount = c[1].trim().toDouble()
            if (amount <= 0.0 || amount.isNaN() || amount.isInfinite()) return null
            val type = c[2].trim().toInt()
            if (type != 0 && type != 1) return null
            val timestamp = c[5].trim().toLongOrNull() ?: run {
                synchronized(DISPLAY_FMT) {
                    try { DISPLAY_FMT.parse(c[5].trim())?.time } catch (_: ParseException) { null }
                } ?: return null
            }
            RecordEntity(
                id = c[0].trim().toLongOrNull() ?: 0L,
                amount = amount,
                type = type,
                categoryId = c[3].trim().toLongOrNull() ?: 0L,
                note = c.getOrNull(4) ?: "",
                timestamp = timestamp,
                bookId = c.getOrNull(7)?.trim()?.toLongOrNull() ?: DEFAULT_BOOK_ID,
                source = c.getOrNull(8)?.trim()?.toIntOrNull() ?: RecordSource.MANUAL,
                itemId = c.getOrNull(9)?.trim()?.toLongOrNull() ?: 0L,
                tags = c.getOrNull(10)?.trim().orEmpty(),
                accountId = c.getOrNull(11)?.trim()?.toLongOrNull() ?: 0L,
                excludeFromStats = parseFlag(c.getOrNull(12)),
                excludeFromBudget = parseFlag(c.getOrNull(13))
            )
        }.getOrNull()
    }

    private fun parseAccount(c: List<String>): AccountEntity? {
        if (c.size < 8) return null
        return runCatching {
            AccountEntity(
                id = c[0].trim().toLongOrNull() ?: 0L,
                name = c[1].trim().ifEmpty { return null },
                type = c[2].trim().toIntOrNull() ?: AccountType.CASH,
                kind = c[3].trim().toIntOrNull() ?: 0,
                initialBalance = c[4].trim().toDoubleOrNull() ?: 0.0,
                icon = c.getOrNull(5)?.trim().orEmpty(),
                colorHex = c.getOrNull(6)?.trim().orEmpty(),
                sortOrder = c[7].trim().toIntOrNull() ?: 0,
                hidden = c.getOrNull(8)?.trim()?.equals("true", ignoreCase = true) ?: false,
                builtIn = c.getOrNull(9)?.trim()?.equals("true", ignoreCase = true) ?: false,
                createdAt = c.getOrNull(10)?.trim()?.toLongOrNull() ?: System.currentTimeMillis()
            )
        }.getOrNull()
    }

    private fun parseTransfer(c: List<String>): TransferEntity? {
        if (c.size < 5) return null
        return runCatching {
            TransferEntity(
                id = c[0].trim().toLongOrNull() ?: 0L,
                fromAccountId = c[1].trim().toLongOrNull() ?: return null,
                toAccountId = c[2].trim().toLongOrNull() ?: return null,
                amount = c[3].trim().toDoubleOrNull() ?: return null,
                timestamp = c[4].trim().toLongOrNull() ?: return null,
                note = c.getOrNull(5)?.trim().orEmpty(),
                bookId = c.getOrNull(6)?.trim()?.toLongOrNull() ?: DEFAULT_BOOK_ID,
                createdAt = c.getOrNull(7)?.trim()?.toLongOrNull() ?: System.currentTimeMillis()
            )
        }.getOrNull()
    }

    private fun parseAdjustment(c: List<String>): BalanceAdjustment? {
        if (c.size < 4) return null
        return runCatching {
            BalanceAdjustment(
                id = c[0].trim().toLongOrNull() ?: 0L,
                accountId = c[1].trim().toLongOrNull() ?: return null,
                delta = c[2].trim().toDoubleOrNull() ?: return null,
                timestamp = c[3].trim().toLongOrNull() ?: return null,
                note = c.getOrNull(4)?.trim().orEmpty(),
                createdAt = c.getOrNull(5)?.trim()?.toLongOrNull() ?: System.currentTimeMillis()
            )
        }.getOrNull()
    }

    private fun parseAttachment(c: List<String>): AttachmentBackup? {
        if (c.size < 3) return null
        val rid = c[0].trim().toLongOrNull() ?: return null
        val name = c[1].trim()
        val b64 = c[2].trim()
        if (name.isBlank() || b64.isBlank()) return null
        // 只保留纯文件名，防止备份文件里夹带路径造成目录穿越
        return AttachmentBackup(rid, name.substringAfterLast('/').substringAfterLast('\\'), b64)
    }

    private fun parseItemCategory(c: List<String>): ItemCategory? {
        if (c.size < 7) return null
        return runCatching {
            ItemCategory(
                id = c[0].trim().toLongOrNull() ?: 0L,
                name = c[1].trim().ifEmpty { return null },
                colorHex = c.getOrNull(2)?.ifBlank { "#78909C" } ?: "#78909C",
                icon = c.getOrNull(3)?.ifBlank { "📦" } ?: "📦",
                builtIn = c[4].trim().equals("true", ignoreCase = true),
                sortOrder = c[5].trim().toIntOrNull() ?: 0,
                parentId = c[6].trim().toLongOrNull() ?: 0L
            )
        }.getOrNull()
    }

    private fun parseItem(c: List<String>): ItemBackup? {
        if (c.size < 12) return null
        return runCatching {
            // v9 字段（index 19/20）；旧备份无这些列，若旧 shelfLifeDays>0 则兜底为「保质期」
            val legacyShelf = c.getOrNull(13)?.trim()?.toIntOrNull() ?: 0
            val parsedValidityType = c.getOrNull(19)?.trim()?.toIntOrNull()
                ?: if (legacyShelf > 0) com.example.ledger.data.ValidityType.SHELF_LIFE
                else com.example.ledger.data.ValidityType.NONE
            val parsedValidityAmount = c.getOrNull(20)?.trim()?.toIntOrNull()
                ?: if (parsedValidityType == com.example.ledger.data.ValidityType.SHELF_LIFE) legacyShelf else 0
            val item = ItemEntity(
                id = c[0].trim().toLongOrNull() ?: 0L,
                name = c[1].trim().ifEmpty { return null },
                categoryId = c[2].trim().toLongOrNull() ?: 0L,
                imagePath = "", // 恢复时重新落盘生成路径，这里先留空
                price = c[5].trim().toDoubleOrNull() ?: 0.0,
                purchaseDate = c[6].trim().toLongOrNull() ?: 0L,
                location = c.getOrNull(7) ?: "",
                quantity = c.getOrNull(8)?.trim()?.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                status = c.getOrNull(9)?.trim()?.toIntOrNull() ?: ItemStatus.IN_USE,
                note = c.getOrNull(10) ?: "",
                bookId = c.getOrNull(11)?.trim()?.toLongOrNull() ?: DEFAULT_BOOK_ID,
                createdAt = c.getOrNull(12)?.trim()?.toLongOrNull() ?: System.currentTimeMillis(),
                shelfLifeDays = c.getOrNull(13)?.trim()?.toIntOrNull() ?: 0,
                extraCost = c.getOrNull(14)?.trim()?.toDoubleOrNull() ?: 0.0,
                countInDailyCost = c.getOrNull(15)?.trim()?.toBooleanStrictOrNull() ?: false,
                remindEnabled = c.getOrNull(16)?.trim()?.toBooleanStrictOrNull() ?: false,
                remindDaysBefore = c.getOrNull(17)?.trim()?.toIntOrNull() ?: -1,
                recordId = c.getOrNull(18)?.trim()?.toLongOrNull() ?: 0L,
                validityType = parsedValidityType,
                validityAmount = parsedValidityAmount,
                validityUnit = c.getOrNull(21)?.trim()?.toIntOrNull() ?: 0,
                fixedExpiryDate = c.getOrNull(22)?.trim()?.toLongOrNull() ?: 0L
            )
            val imageFile = c.getOrNull(3)?.trim().orEmpty()
                .substringAfterLast('/').substringAfterLast('\\')
            val b64 = c.getOrNull(4)?.trim().orEmpty()
            ItemBackup(
                item,
                if (imageFile == "." || imageFile == "..") "" else imageFile,
                b64,
                decodeExtraFees(c.getOrNull(23))
            )
        }.getOrNull()
    }

    /** 标准 CSV 行解析：支持双引号包裹、内部 "" 转义、字段内换行。供通用适配器复用。 */
    internal fun parseRows(input: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuote = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                inQuote -> {
                    if (ch == '"') {
                        if (i + 1 < input.length && input[i + 1] == '"') {
                            field.append('"'); i++
                        } else {
                            inQuote = false
                        }
                    } else {
                        field.append(ch)
                    }
                }
                ch == '"' && field.isEmpty() -> inQuote = true
                ch == ',' -> { row.add(field.toString()); field.setLength(0) }
                ch == '\n' -> {
                    row.add(field.toString()); field.setLength(0)
                    if (row.any { it.isNotBlank() }) rows.add(row.toList())
                    row.clear()
                }
                ch == '\r' -> { /* CRLF 的 \r 忽略 */ }
                else -> field.append(ch)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            if (row.any { it.isNotBlank() }) rows.add(row.toList())
        }
        return rows
    }

    private fun row(vararg cells: String): String =
        cells.joinToString(",") { escape(it) }

    internal fun escape(s: String): String =
        if (s.contains(',') || s.contains('"') || s.contains('\n') || s.contains('\r')) {
            "\"" + s.replace("\"", "\"\"") + "\""
        } else s

    private fun trimAmount(v: Double): String =
        if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
}
