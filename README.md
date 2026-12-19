# 墨阅 (MoRead) — 安卓离线多格式阅读器

一款纯粹的本地离线 Android 电子书阅读器：**无需登录、无广告、零网络权限**（`AndroidManifest.xml` 中不申请 `INTERNET` 权限），所有书籍与阅读进度仅保存在手机本地。

## 核心功能

### 1. 多格式本地导入
通过系统文件选择器（SAF）支持一次导入多本书籍，并支持从文件管理器直接点击用“墨阅”打开：

| 格式 | 解析与渲染能力 | 调字号 | 语音朗读 | 说明 |
| --- | --- | :---: | :---: | --- |
| **EPUB** | ZIP + OPF + NCX/NAV 目录 + 封面提取 + XHTML 排版 | ✅ | ✅ | 完整支持 EPUB 2 / 3 |
| **PDF** | Android 原生 `PdfRenderer` 渲染 + 双指缩放 + `pdfbox-android` 文本提取 | — | ✅ | 支持文字层朗读与搜索 |
| **TXT** | 自动识别 UTF-8 / UTF-16 / GB18030 / GBK / Big5 + 智能分章 | ✅ | ✅ | 长文本自动分块防 OOM |
| **AZW / AZW3 / MOBI** | 纯 Kotlin PalmDB / PalmDOC / MOBI / EXTH / 封面解析与 LZ77 解压 | ✅ | ✅ | **仅限无 DRM 书籍**；加密书会给出明确提示 |
| **FB2** | XML 解析元数据、Base64 封面与嵌套 `<section>` 目录（兼容 `.fb2.zip`） | ✅ | ✅ | 完整支持 |
| **DOCX** | OOXML 解析 `docProps/core.xml` 与 `word/document.xml` 标题/粗斜体/表格 | ✅ | ✅ | 自动按标题样式生成目录 |
| **CBZ** | ZIP 漫画包自然序分页、降采样与 LRU 缓存 | — | — | 支持从左到右 / 从右到左 / 条漫 |
| **CBR** | 基于 `junrar` 原生支持 RAR4 漫画包 | — | — | RAR5/加密包将给出转换提示 |
| **DjVu** | 容器魔数与页数解析 + `TXTa` 未压缩文本层提取 | — | ✅（文本层） | IW44/JB2 扫描图渲染可按 [README_DJVU_NDK.md](app/src/main/cpp/README_DJVU_NDK.md) 接入 DjVuLibre NDK |
| **HTML / HTM / XHTML** | 基于 Jsoup 解析标题目录、段落、引用、代码块与表格 | ✅ | ✅ | 自动识别字符集 |
| **MD / RTF（扩展）** | Markdown 与 RTF 正文提取（含 `\uN` 中文还原） | ✅ | ✅ | 额外附赠 |

### 2. 阅读进度自动记忆（中途退出下次接着读）
每本书在本地 Room 数据库持久化记录以下字段：
- `lastChapterIndex` / `lastChapterTitle`（上次章或页）
- `lastCharOffset`（章内精确字符偏移：**切换字号或旋转屏幕后仍精准回到同一句话**）
- `lastScrollOffset`（滚动模式像素偏移微调）
- `lastProgressPercent`（全书综合进度）
- `lastTtsSentenceIndex`（语音朗读停在哪一句）
- `lastReadAt` 与 `totalReadingSeconds`（最近阅读时间与累计时长）

触发即时保存的时机：停止滚动后防抖保存、切换章节/页码、点击返回、切后台/锁屏（`ON_PAUSE` / `ON_STOP`）、退出界面（`onDispose` / `onCleared`）、切换翻页模式、以及语音朗读逐句推进时。  
下次进入书架顶部会展示**「继续上次阅读」**卡片，打开书籍后直接跳回上次位置并弹出轻提示（支持一键“从头读”）。

### 3. 阅读体验与排版
- **字号大小调节**：快捷 `A-` / `A+` 与平滑滑块（`12sp`–`36sp`）
- **行间距、段间距、左右页边距、段首缩进**自由调整
- **字体切换**：系统默认 / 宋体 / 无衬线 / 等宽 / **导入自定义 `.ttf`、`.otf` 字体**
- **5 套护眼主题**：宣纸、素白、豆绿、柔灰、暗夜（OLED）
- **翻页方式**：左右翻页（真分页）与上下滚动两种模式 + **音量键翻页** + 屏幕常亮 + 独立亮度调节
- **自动翻页**：支持**定时翻页**（2–60 秒/页，顶部细进度条）与**平滑滚屏**（可调速度）
- **目录 / 书签 / 书内全文搜索**

### 4. 离线语音读书（TTS）
- 使用 Android 系统内置 `TextToSpeech`，离线可用，无需登录。
- **音色选择面板**：列出本机已安装的语音包，优先中文并标识「离线可用」，支持一键试听和跳转系统语音设置下载更多语音包。
- **语速（0.5x–3.0x）与音调（0.5–2.0）**调节。
- **后台前台服务 (`TtsService`)**：锁屏/切后台持续朗读，带通知栏上一句/暂停/下一句/停止按钮。
- **定时关闭**：15 / 30 / 45 / 60 分钟 / 本章结束。
- 阅读页高亮跟随当前朗读句子，并自动翻页/滚屏。

### 5. 本地备份（无账号跨机迁移）
在「设置与格式说明」中可将全部书籍的阅读进度与书签导出为本地 JSON 文件，或从 JSON 备份恢复。

---

## 构建 APK 的两种方式

> 当前开发机暂未安装 JDK / Android SDK，你可任选以下方式构建可安装的 `.apk`：

### 方式一：Android Studio 本地编译（推荐）
1. 安装 Android Studio（自带 JDK 17 与 Android SDK）。
2. 使用 Android Studio 打开本目录 `f:\AI_WorkSpace\AntigravityWorkSpace\SDK`。
3. 等待 Gradle 8.9 自动同步完成（若需命令行 wrapper，可运行 `gradle wrapper` 生成）。
4. 点击 **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**，生成的 APK 位于：
   `app/build/outputs/apk/debug/app-debug.apk`
5. 拷贝至安卓手机点击安装即可。

### 方式二：GitHub Actions 云端自动打包（无需本地装环境）
1. 将本工程推送到你的 GitHub 仓库（`.github/workflows/build-apk.yml` 已配置好）。
2. 在仓库 **Actions** 页面等待 `Build Android Debug APK` 自动运行完成（自动执行单元测试 + 编译 Debug APK）。
3. 在运行结果底部的 **Artifacts** 中下载 `MoRead-debug-apk` 即可安装到手机。

## 工程技术栈
- Kotlin 2.0.21 + Jetpack Compose + Material 3（BOM 2024.12.01）
- Navigation Compose 2.8.5 + Room 2.6.1（KSP）+ DataStore Preferences 1.1.1
- Jsoup 1.18.3 / `pdfbox-android` 2.0.27.0 / `junrar` 7.5.5 / `kotlinx-serialization-json` 1.7.3
- 最低兼容 Android 7.0 (`minSdk = 24`)，目标 Android 15 (`targetSdk = 35`)
