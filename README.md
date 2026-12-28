# GetAV for Android

基于 `missav-android` 原生架构独立适配的 **GetAV (`https://getav.live/zh`)** Android 客户端，采用 **Kotlin + Jetpack Compose (Material 3 深色主题) + Media3 ExoPlayer + Coil + Android WebView** 构建，支持 Android 10（API 29）及以上手机与平板设备。

## 功能特性

- **五标签导航**：首页、发现、收藏、我的、搜索，各 Tab 独立维护页面栈；首页再次点击“首页”标签可平滑回顶或刷新。
- **首页与缓存**：
  - 适配 GetAV `/zh` 首页分区（大家正在看等）与「加载更多」续载；
  - 本地首屏快照秒开 + Coil 内存/磁盘封面缓存与预取；
  - 横竖屏自适应行对齐网格（手机 2 列 / 竖屏平板 3 列 / 横屏平板 4 列，横屏主推限宽 460dp）。
- **发现频道与索引目录**：
  - 最近更新 (`/zh/latest?sort=uploadDate&page=1`)、热门影片 (`/zh/hot`)；
  - 片库专区：有码、无码、无码流出、精校字幕、4K 超清；
  - 索引目录：演员 (`/zh/stars`)、题材分类 (`/zh/genres`)、片商 (`/zh/studios`)、系列 (`/zh/series`)、番号前缀 (`/zh/codes`)、导演 (`/zh/directors`)；
  - 列表页支持排序切换、页码跳转与滚动自动续载。
- **全站搜索**：适配 `/zh/search?q=...`，支持本地搜索历史（最近 30 条）、本地收藏/历史即时匹配与简繁体自动回退搜索。
- **双模播放器**：
  - **原生 Media3 ExoPlayer 模式**：自动等待/跳过前置广告并嗅探正片视频流与 WebVTT 字幕，支持倍速（0.5×～2.0×）、长按 2.0×、双击 ±10s、进度记忆、精确时间跳转与横屏全屏；
  - **网页播放器切换**：右上角设置菜单或异常页一键切换至内嵌站点播放器，直接使用站点的 AI 精校字幕、无码/有码版本切换与全屏播放。
- **站点验证**：内置 Cloudflare 人机验证弹窗，完成后自动续载当前页面。

## 构建

```bash
./gradlew testDebugUnitTest assembleDebug
```
