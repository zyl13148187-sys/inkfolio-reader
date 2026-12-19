<div align="center">

# 墨卷阅读 (InkFolio Reader)

**Android 原生 · 纯本地全格式漫画与电子书双核阅读器**

简体中文 | [English](README_EN.md)

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-1F4D3F?style=flat-square)](https://github.com/zyl13148187-sys/inkfolio-reader/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20%2B%20M3-9A431D?style=flat-square)](#技术栈)
[![Release](https://img.shields.io/github/v/release/zyl13148187-sys/inkfolio-reader?style=flat-square&color=1F4D3F)](https://github.com/zyl13148187-sys/inkfolio-reader/releases)

</div>

---

## 简介

**墨卷阅读（InkFolio Reader）** 是一款完全离线的 Android 原生阅读器，使用 Kotlin + Jetpack Compose + Material 3 构建，面向重度本地漫画与电子书藏书用户，以「东方纸墨 · 安静书房」为视觉理念，兼顾高帧率流畅体验与整洁的藏书秩序。

## 核心特性

1. **全格式双核引擎**
   - **漫画 / 版式核心**：支持 `CBZ`、`ZIP`（兼容 UTF-8 / GBK 中文文件名）、`CBR`、`RAR`、`CB7`、`7Z`、`CBT`、`TAR`、**本地图片文件夹**、**图漫 EPUB 智能分流**、`PDF`；按页流式读取，零解压垃圾落盘。
   - **电子书排版核心**：基于原生 Android `StaticLayout` + 120Hz `HorizontalPager` 极速分页，支持 `EPUB`（EPUB2/EPUB3 内嵌插图与多级目录）、`MOBI`、`AZW3 (KF8)`、`PRC`、`FB2`、`TXT`（自动识别 UTF-8 / GBK / GB18030 / Big5 / UTF-16 编码与正则智能分章）、`HTML`、`Markdown`。
2. **东方纸墨 UI 设计（v1.2.0 全面打磨）**
   - **三套高对比度纸墨主题**：宣纸暖光（WCAG AA ≥4.5:1 对比度校准）、松烟深夜、水墨屏高对比（E-Ink），并支持跟随系统动态取色。
   - **线装文库本题签书衣**：无封面的纯文本 TXT/EPUB 自动通过 Canvas 绘制五色古籍纸布底色、左侧四眼线装穿线与白宣竖排宋体题签框。
   - **书匣阶梯叠卡 & 案头展卷**：多册合集与单行本网格像素级基线对齐；未读书籍隐藏进度灰槽，在读书籍在封面底缘呈现微进度线，读毕展示朱砂「已读毕」字印；首屏置顶「案头展卷」一键续读焦点区。
   - **纸墨自适应浮动控制坞**：阅读器顶栏与底栏随当前纸张浅色/暗色模式自适应，配备章节进度悬浮气泡与四宫格实时状态副标。
3. **本地一键全盘智能扫描与多册归帙**
   - 自动按「图片占比 vs 文字量」区分漫画与电子书，跳过系统缓存与杂包；支持常用目录快扫与 SAF 免权限多文件导入。
   - 三级同名多册自动归并：`ComicInfo.xml` / EPUB 系列元数据 → 专属父目录感知 → 文件名去噪正则聚类 + 自然排序（Natural Sort）；支持长按手动合并、重命名、换封面（本地相册或联网检索）、拆出单册、解散合集。
4. **阅读器内「选册 + 目录 + 书签」三 Tab 抽屉 & 跨册连读**
   - 阅读中随时唤出目录/选册/书签抽屉，一键跳转合集内任意册数或漫画页码缩略图，支持读完末页继续翻页自动无缝衔接下一册。

## 下载与安装

前往 [GitHub Releases](https://github.com/zyl13148187-sys/inkfolio-reader/releases) 下载最新版本的 `InkFolio-Reader-v*.apk`，在 Android 8.0 及以上设备直接安装（旧版本可直接覆盖安装，保留书架记录与阅读进度）。

## 技术栈

- **语言与界面**：Kotlin、Jetpack Compose、Material 3、Coil
- **数据持久化**：Room SQLite、DataStore Preferences
- **归档与格式解析**：Apache Commons Compress、XZ、JunRAR、juniversalchardet、Jsoup

## 本地构建

需要 JDK 17、Android SDK（API 34）与 Gradle 8.7+：

```bash
gradle testDebugUnitTest assembleDebug
```

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。
