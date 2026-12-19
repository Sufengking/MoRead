# 可选原生 NDK 扩展：DjVuLibre 渲染引擎

本工程的 `DjVuBookParser` 已内置纯 Kotlin 实现的 DjVu 二进制头/Chunk 解析器，能够：
- 校验 `AT&TFORM` / `DJVM` / `DJVU` 容器格式；
- 读取单页/多页数量、尺寸等元数据；
- 在存在未压缩文本层 (`TXTa`) 时直接提取可阅读、可朗读文字。

对于仅包含 IW44 / JB2 压缩扫描图像层的 DjVu 文件，需要链接 C/C++ 原生库 **DjVuLibre** 才能将页面光栅化为 Bitmap。

## 接入步骤
1. 将 DjVuLibre 源码（LGPL/GPL 许可注意合规）放入 `app/src/main/cpp/third_party/djvulibre/`。
2. 编写 `djvu_jni.cpp` 实现 `com.moread.app.parser.NativeDjVuEngine` 中声明的 JNI 方法：
   - `nativeOpen(path: String): Long`
   - `nativeGetPageCount(handle: Long): Int`
   - `nativeGetPageText(handle: Long, pageIndex: Int): String?`
   - `nativeRenderPage(handle: Long, pageIndex: Int, bitmap: Bitmap): Boolean`
   - `nativeClose(handle: Long)`
3. 在 `app/build.gradle.kts` 的 `android` 块启用 `externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }`。
4. `NativeDjVuEngine` 在运行时通过 `System.loadLibrary("moread_djvu")` 自动检测并启用硬件渲染，无需修改上层阅读器代码。
