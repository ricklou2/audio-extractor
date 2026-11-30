# AudioExtractor

An Android app that extracts high-quality audio from videos in one tap. Heavily customized from the open-source project [AudioPeel](https://github.com/tianxing-ovo/AudioPeel) (MIT License).

---

## English

AudioExtractor runs fully on-device. It is ad-free and needs no network connection. Pick a video and it is converted to high-quality audio and saved automatically.

### Features

| Feature | Description |
|---|---|
| Two import entries | Share from another app, or open with this app from a file manager |
| In-app file browser | Full-screen Material3 browser without extension filtering; shows hidden files and `.nomedia` |
| Output formats | MP3 / M4A / WAV / FLAC |
| Unified output spec | Forced to 16-bit / 48 kHz / stereo for every format |
| Auto save | Written to `Music/AudioExtractor/` when conversion finishes |
| Original filenames | Output keeps the video's file name; duplicates get a `_1`/`_2` suffix, never overwritten |
| Share after conversion | Customizable file name, one tap to open the system share sheet |
| Permission handling | Requests All Files Access on first launch and re-prompts if not granted |

### Encoding parameters

| Format | Parameters |
|---|---|
| MP3 | `libmp3lame`, 320 kbps constant bitrate |
| M4A | `aac`, 192 kbps (faststart) |
| WAV | `pcm_s16le`, 16-bit PCM |
| FLAC | `flac`, compression level 5 |

When the built-in native AAC decoder fails on a malformed or damaged track, the app falls back to the Android system decoder (`MediaExtractor` + `MediaCodec`), produces 16-bit PCM, then re-encodes it, with duration and decodability checks so no broken file is left behind.

### Downloads (v1.4.2 / versionCode 8)

Pre-built APKs are in the [`bins/`](bins) folder.

| File | ABI | Size | MD5 |
|---|---|---|---|
| `AudioExtractor_v1.4.2_arm64.apk` | arm64-v8a | ~27.9 MB | `dad6f018959c9e3bd4f361ae3ffc5c0c` |
| `AudioExtractor_v1.4.2_arm.apk` | armeabi-v7a | ~26.4 MB | `9f09c25af4881eb08e6ed54e77159151` |
| `AudioExtractor_v1.4.2_x64.apk` | x86_64 | ~33.9 MB | `ed70306663afbf00f0eae0812e9de5e2` |
| `AudioExtractor_v1.4.2_universal.apk` | all ABIs | ~83.4 MB | `5f9d934184d14a96659eeaec7286e94d` |

Most modern phones should use the arm64 build; use the universal build if you are unsure.

### Build from source

Requirements: JDK 17 and Android SDK platform 36 (Android 16) with build-tools 36.0.0.

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
cd source
./gradlew assembleRelease --no-daemon
```

No keystore is shipped in this repository. Provide your own signing key through environment variables:

```bash
export KSTOREFILE=/path/to/your.keystore
export KSTOREPWD=your_store_password
export KEYALIAS=your_key_alias
export KEYPWD=your_key_password
```

The four split APKs are output under `app/build/outputs/apk/release/`.

### Native libraries

Transcoding uses the prebuilt **ffmpeg-kit-audio 6.0.1** (`io.github.maxrave-dev` fork); the native code is not compiled here.

- Full ffmpeg-kit C source: [`native/ffmpeg-kit-6.0/`](native/ffmpeg-kit-6.0), licensed under the GNU LGPL v3.0
- Java/JNI sources and the prebuilt AAR: [`native/ffmpeg-kit-audio-6.0.1/`](native/ffmpeg-kit-audio-6.0.1)
- Per-ABI shared objects: [`native/lib/`](native/lib)
- FFmpeg upstream: <https://ffmpeg.org>

### Repository layout

```
audio-extractor/
├── README.md          # This document
├── bins/              # Pre-built release APKs
├── source/            # Full Kotlin/Java application source
└── native/            # ffmpeg-kit source, AAR and per-ABI .so files
```

---

## 简体中文

AudioExtractor 在本机运行，无广告、无需联网，选择视频后一键转换为高质量音频并自动保存。

### 功能

| 功能 | 说明 |
|---|---|
| 双入口导入 | 第三方 App「分享」到本应用，或文件管理器「打开方式」选择本应用 |
| 应用内文件浏览器 | 全屏 Material3 风格，无扩展名过滤，可显示隐藏文件与 `.nomedia` |
| 输出格式 | MP3 / M4A / WAV / FLAC |
| 统一输出规格 | 全部强制 16bit / 48kHz / 双声道 |
| 自动保存 | 转换完成自动写入 `Music/AudioExtractor/` |
| 原始文件名 | 沿用视频原文件名，同名自动追加 `_1`/`_2` 序号，不覆盖 |
| 转换后分享 | 文件名可自定义，一键调用系统分享面板 |
| 权限管理 | 首次进入请求「所有文件访问权限」，未授权每次进入自动引导 |

### 输出编码参数

| 格式 | 参数 |
|---|---|
| MP3 | `libmp3lame`，320kbps 固定比特率 |
| M4A | `aac`，192kbps（faststart） |
| WAV | `pcm_s16le`，16bit PCM |
| FLAC | `flac`，压缩等级 5 |

当内置 native AAC 解码器遇到不规范或损坏音轨失败时，应用会自动切换 Android 系统解码器（`MediaExtractor` + `MediaCodec`）解出 16bit PCM 再重编码，并做时长与可解码性校验，不会留下残缺文件。

### 下载（v1.4.2 / versionCode 8）

预编译 APK 位于 [`bins/`](bins) 目录。

| 文件 | 架构 | 大小 | MD5 |
|---|---|---|---|
| `AudioExtractor_v1.4.2_arm64.apk` | arm64-v8a | 约 27.9 MB | `dad6f018959c9e3bd4f361ae3ffc5c0c` |
| `AudioExtractor_v1.4.2_arm.apk` | armeabi-v7a | 约 26.4 MB | `9f09c25af4881eb08e6ed54e77159151` |
| `AudioExtractor_v1.4.2_x64.apk` | x86_64 | 约 33.9 MB | `ed70306663afbf00f0eae0812e9de5e2` |
| `AudioExtractor_v1.4.2_universal.apk` | 三架构合一 | 约 83.4 MB | `5f9d934184d14a96659eeaec7286e94d` |

绝大多数现代手机使用 arm64 包；不确定时请使用 universal 通用包。

### 从源码构建

环境要求：JDK 17、Android SDK platform 36（Android 16）与 build-tools 36.0.0。

```bash
export JAVA_HOME=/你的/jdk-17/路径
export ANDROID_HOME=/你的/android-sdk/路径
cd source
./gradlew assembleRelease --no-daemon
```

本仓库不包含任何签名密钥，请通过环境变量提供你自己的密钥：

```bash
export KSTOREFILE=/你的/keystore/路径
export KSTOREPWD=你的仓库密码
export KEYALIAS=你的密钥别名
export KEYPWD=你的密钥密码
```

四个分架构 APK 输出在 `app/build/outputs/apk/release/`。

### Native 库

转码使用预编译的 **ffmpeg-kit-audio 6.0.1**（`io.github.maxrave-dev` 分支），未自行编译 native。

- ffmpeg-kit 完整 C 源码：[`native/ffmpeg-kit-6.0/`](native/ffmpeg-kit-6.0)，采用 GNU LGPL v3.0 许可
- Java/JNI 源码与预编译 AAR：[`native/ffmpeg-kit-audio-6.0.1/`](native/ffmpeg-kit-audio-6.0.1)
- 分架构 so：[`native/lib/`](native/lib)
- FFmpeg 上游：<https://ffmpeg.org>

### 目录结构

```
audio-extractor/
├── README.md          # 本文档
├── bins/              # 预编译正式版 APK
├── source/            # 完整 Kotlin/Java 应用源码
└── native/            # ffmpeg-kit 源码、AAR 与分架构 so
```

---

## 繁體中文

AudioExtractor 於本機執行，無廣告、無需連網，選擇影片後一鍵轉換為高品質音訊並自動儲存。

### 功能

| 功能 | 說明 |
|---|---|
| 雙入口匯入 | 第三方 App「分享」到本應用，或檔案管理員「開啟方式」選擇本應用 |
| 應用內檔案瀏覽器 | 全螢幕 Material3 風格，無副檔名過濾，可顯示隱藏檔案與 `.nomedia` |
| 輸出格式 | MP3 / M4A / WAV / FLAC |
| 統一輸出規格 | 全部強制 16bit / 48kHz / 雙聲道 |
| 自動儲存 | 轉換完成自動寫入 `Music/AudioExtractor/` |
| 原始檔名 | 沿用影片原始檔名，同名自動加上 `_1`/`_2` 序號，不覆蓋 |
| 轉換後分享 | 檔名可自訂，一鍵呼叫系統分享面板 |
| 權限管理 | 首次進入請求「所有檔案存取權限」，未授權每次進入自動引導 |

### 輸出編碼參數

| 格式 | 參數 |
|---|---|
| MP3 | `libmp3lame`，320kbps 固定位元率 |
| M4A | `aac`，192kbps（faststart） |
| WAV | `pcm_s16le`，16bit PCM |
| FLAC | `flac`，壓縮等級 5 |

當內建 native AAC 解碼器遇到不規範或損毀音軌而失敗時，應用會自動切換 Android 系統解碼器（`MediaExtractor` + `MediaCodec`）解出 16bit PCM 再重新編碼，並進行時長與可解碼性檢查，不會留下殘缺檔案。

### 下載（v1.4.2 / versionCode 8）

預編譯 APK 位於 [`bins/`](bins) 目錄。

| 檔案 | 架構 | 大小 | MD5 |
|---|---|---|---|
| `AudioExtractor_v1.4.2_arm64.apk` | arm64-v8a | 約 27.9 MB | `dad6f018959c9e3bd4f361ae3ffc5c0c` |
| `AudioExtractor_v1.4.2_arm.apk` | armeabi-v7a | 約 26.4 MB | `9f09c25af4881eb08e6ed54e77159151` |
| `AudioExtractor_v1.4.2_x64.apk` | x86_64 | 約 33.9 MB | `ed70306663afbf00f0eae0812e9de5e2` |
| `AudioExtractor_v1.4.2_universal.apk` | 三架構合一 | 約 83.4 MB | `5f9d934184d14a96659eeaec7286e94d` |

絕大多數現代手機使用 arm64 包；不確定時請使用 universal 通用包。

### 從原始碼建置

環境需求：JDK 17、Android SDK platform 36（Android 16）與 build-tools 36.0.0。

```bash
export JAVA_HOME=/你的/jdk-17/路徑
export ANDROID_HOME=/你的/android-sdk/路徑
cd source
./gradlew assembleRelease --no-daemon
```

本倉庫不包含任何簽章金鑰，請透過環境變數提供你自己的金鑰：

```bash
export KSTOREFILE=/你的/keystore/路徑
export KSTOREPWD=你的倉庫密碼
export KEYALIAS=你的金鑰別名
export KEYPWD=你的金鑰密碼
```

四個分架構 APK 輸出於 `app/build/outputs/apk/release/`。

### Native 函式庫

轉碼使用預編譯的 **ffmpeg-kit-audio 6.0.1**（`io.github.maxrave-dev` 分支），未自行編譯 native。

- ffmpeg-kit 完整 C 原始碼：[`native/ffmpeg-kit-6.0/`](native/ffmpeg-kit-6.0)，採用 GNU LGPL v3.0 授權
- Java/JNI 原始碼與預編譯 AAR：[`native/ffmpeg-kit-audio-6.0.1/`](native/ffmpeg-kit-audio-6.0.1)
- 分架構 so：[`native/lib/`](native/lib)
- FFmpeg 上游：<https://ffmpeg.org>

### 目錄結構

```
audio-extractor/
├── README.md          # 本文件
├── bins/              # 預編譯正式版 APK
├── source/            # 完整 Kotlin/Java 應用原始碼
└── native/            # ffmpeg-kit 原始碼、AAR 與分架構 so
```

---

## License

Licensed under the MIT License. This project is based on [AudioPeel](https://github.com/tianxing-ovo/AudioPeel) (Copyright © 2026 晨晨ovo); the original copyright and permission notice are retained in the [LICENSE](LICENSE) file. The bundled FFmpeg/ffmpeg-kit components are separately licensed under the GNU LGPL v3.0.

---

## Donate

**English:** If you would like to donate to me:

**简体中文：** 如果你想捐赠支持我：

**繁體中文：** 如果你想捐贈支持我：

- USDT (BEP20): `0xf411865df639a6c39ba628856c4b193a3f7779a0`
- USDT (TRC20): `TCcHxQaE9As3a2nUBPYXXgue4HsPeHot8s`
- USDT (ERC20): `0xf411865df639a6c39ba628856c4b193a3f7779a0`
- HKD (FPS): Bank `930 EPAYLINKS TECHNOLOGY CO., LIMITED`; Account `ricklou2@outlook.com`
