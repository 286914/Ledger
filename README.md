# Ledger 记账本

一款基于 Android 原生技术栈（Kotlin + Jetpack Compose）的记账与记物 App。数据全部保存在本地，支持账单与实物双轨管理、AI 识图记账、附件管理、本地备份与 WebDAV 云同步，并内置一个可供外部智能体调用的本地 MCP 服务。

## 功能特性

### 账单
- **明细 / 日历 / 搜索**：按日期流、月历、条件检索三种方式查看账单；月历支持农历与节日显示。
- **多种记账方式**：手动记账、识图记账（拍照/相册 + AI 识别金额与商户）、文本识别记账。
- **账单编辑与详情**：行内快速编辑、退款标记、备注、附件图片，可与实物双向关联。
- **分类与账本**：一级/二级分类管理，多账本切换；无图标分类自动显示首字。
- **多选批处理**：全选（可二次取消）、批量改分类、删除、统计、导出，多选后保留分类图标。

### 记物
- **实物台账**：记录物品名称、分类、价格、购买日期、数量、位置、状态、备注与主图。
- **有效期体系**：支持保质期/保修期、临期阈值自定义、首页临期提醒、日均成本计算。
- **账单联动**：从账单详情「记录物品」自动带入金额/日期/账本并双向关联，或记账时同步记物。
- **多选批处理**：统计（分类/状态汇总）、改分类、删除；多选时自动隐藏悬浮按钮与导航栏避免误触。
- **记物统计 / 分类管理**：按分类与状态的可视化统计。

### 数据与同步
- **本地备份 / 导入导出**：账单与记物分开备份，支持 CSV 通用格式与本 App 专用格式（可含图片）。
- **附件管理**：识物图片与账单图片分模块查看、预览，一键清理已无引用的孤儿图片。
- **云同步**：WebDAV 同步，支持自动同步与每日同步限制。
- **本地存储**：Room 数据库（当前版本 9），图片保存在 App 内部目录。

### 智能与扩展
- **AI 识别**：可配置识图服务商（OCR/VLM），用于小票与文本识别记账。
- **本地 MCP 服务**：内置 JSON-RPC MCP 服务，向外部智能体（如小爱等）暴露账单/物品查询与写入工具，可在设置中开启。

## 技术栈

| 类别 | 技术 |
|---|---|
| 语言 | Kotlin 1.9.24 |
| UI | Jetpack Compose（Material 3，Compose BOM 2024.12.01）|
| 架构 | Navigation Compose + ViewModel + StateFlow |
| 本地存储 | Room 2.6.1（KSP）、SharedPreferences |
| 依赖注入 | 手动 ViewModel 工厂 |
| 构建 | Gradle 8.14.9 + Android Gradle Plugin 8.13.0 + Kotlin KSP 1.9.24-1.0.20 |
| SDK | compileSdk / targetSdk 35，minSdk 24（启用 desugaring 支持 java.time）|
| 其他 | 协程、WebDAV、base64 图片、JSON-RPC（MCP）|

## 构建

环境要求：JDK 17、Android SDK（compileSdk 35）、Gradle 8.14.9。

项目未提交 `gradlew` 脚本，可使用本机 Gradle 构建：

```bash
# 设置 JAVA_HOME 后执行
gradle assembleRelease --no-daemon
```

产物位于 `app/build/outputs/apk/release/app-release.apk`。release 包使用 debug 签名以便直接安装，并开启了代码压缩与资源收缩（R8）。

> 说明：`local.properties`（SDK 路径）与 `gradle/local-dist/`（离线 Gradle 发行版）为本地文件，未纳入版本库。clone 后请确保 `local.properties` 中的 `sdk.dir` 指向本机 Android SDK。

## 版本

当前版本：**v1.0.0**（versionCode 3，正式版）。

更新日志与功能说明见 App 内「设置」页底部的「检查更新」页面。

## 许可

本项目采用仓库中的 LICENSE 许可证。
