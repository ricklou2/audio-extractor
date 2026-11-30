package com.ricklou.audio.extractor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.core.graphics.scale
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import com.ricklou.audio.extractor.utils.PcmDecoder
import com.ricklou.audio.extractor.utils.resolveSourceBaseName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 音频提取格式
 */
enum class OutputFormat(val extension: String) {
    MP3("mp3"), M4A("m4a"), WAV("wav"), FLAC("flac")
}

/**
 * 音频提取状态
 */
sealed class ExtractionState {
    data object Idle : ExtractionState()
    data class Processing(val progress: Float) : ExtractionState()
    data object Cancelled : ExtractionState()
    data class Success(val outPath: String) : ExtractionState()
    data class Error(val message: String? = null, val messageResId: Int? = null) : ExtractionState()
}

/**
 * 视频元数据
 */
data class VideoMetadata(
    val durationMs: Long = 0L,
    val fileSize: Long = 0L,
    val audioCodec: String? = null,
    val thumbnail: Bitmap? = null,
)

/**
 * 主视图模型
 */
class MainViewModel : ViewModel() {
    private val _state = MutableStateFlow<ExtractionState>(ExtractionState.Idle)
    val state: StateFlow<ExtractionState> = _state.asStateFlow()
    private val _selectedUri = MutableStateFlow<Uri?>(null)
    val selectedUri: StateFlow<Uri?> = _selectedUri.asStateFlow()
    private val _selectedFormat = MutableStateFlow(OutputFormat.M4A)
    val selectedFormat: StateFlow<OutputFormat> = _selectedFormat.asStateFlow()
    private val _videoMetadata = MutableStateFlow<VideoMetadata?>(null)
    val videoMetadata: StateFlow<VideoMetadata?> = _videoMetadata.asStateFlow()
    private var lastProgressUpdate = 0L

    @Volatile
    private var currentSessionId: Long? = null

    @Volatile
    private var cancelRequested = false

    /**
     * 探测视频内嵌音频编码
     *
     * @return Pair(源编码名, 推荐输出格式)
     */
    private fun detectAudio(context: Context, uri: Uri): Pair<String, OutputFormat>? {
        // 创建媒体提取器
        val extractor = MediaExtractor()
        try {
            // 设置数据源
            extractor.setDataSource(context, uri, null)
            // 遍历所有轨道
            for (i in 0 until extractor.trackCount) {
                // 获取轨道格式
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                // 判断是否为音轨
                if (!mime.startsWith("audio/")) continue
                // 按完整 MIME 映射为内部编码名
                val codec = when (mime) {
                    "audio/mp4a-latm" -> "aac"
                    "audio/mpeg" -> "mp3"
                    "audio/flac" -> "flac"
                    "audio/vorbis" -> "vorbis"
                    "audio/opus" -> "opus"
                    "audio/raw" -> "pcm"
                    else -> mime.removePrefix("audio/")
                }
                // 根据编码名推荐输出格式
                val recommended = when (codec) {
                    "aac" -> OutputFormat.M4A
                    "mp3" -> OutputFormat.MP3
                    "flac" -> OutputFormat.FLAC
                    else -> OutputFormat.M4A
                }
                return codec to recommended
            }
        } catch (e: Exception) {
            Log.w("AudioPeel", "检测音频编码失败: ${e.message}", e)
        } finally {
            runCatching { extractor.release() }.onFailure {
                Log.w(
                    "AudioPeel", "释放 MediaExtractor 失败", it
                )
            }
        }
        return null
    }

    /**
     * 选择视频文件
     *
     * @param context 上下文
     * @param uri 视频URI
     */
    fun selectVideo(context: Context, uri: Uri?) {
        // 获取全局Application上下文
        val appContext = context.applicationContext
        // 释放旧缩略图内存
        _videoMetadata.value?.thumbnail?.let { bitmap ->
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        _videoMetadata.value = null
        // 更新当前选中的视频URI
        _selectedUri.value = uri
        // 更新状态为空闲
        _state.value = ExtractionState.Idle
        // 如果视频URI为空
        if (uri == null) {
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // 获取Pair(源编码名, 推荐输出格式)
                val detected = detectAudio(appContext, uri)
                // 如果检测到音频编码
                if (detected != null) {
                    // 更新当前选定的输出格式
                    _selectedFormat.value = detected.second
                }
                // 提取视频元数据
                val metadata = extractVideoMetadata(appContext, uri, detected?.first)
                _videoMetadata.value = metadata
            }
        }
    }

    /**
     * 提取视频元数据
     *
     * @param context 上下文
     * @param uri 视频URI
     * @param audioCodec 音频编码
     * @return 视频元数据
     */
    private fun extractVideoMetadata(
        context: Context,
        uri: Uri,
        audioCodec: String?,
    ): VideoMetadata {
        // 获取文件大小
        val fileSize = resolveFileSize(context, uri)
        // 获取时长和缩略图
        var durationMs = 0L
        var thumbnail: Bitmap? = null
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
            thumbnail = extractThumbnail(retriever, durationMs)
        } catch (e: Exception) {
            Log.w("AudioPeel", "提取视频元数据失败: ${e.message}", e)
        } finally {
            runCatching { retriever.release() }.onFailure {
                Log.w(
                    "AudioPeel", "释放 MediaMetadataRetriever 失败", it
                )
            }
        }
        return VideoMetadata(
            durationMs = durationMs,
            fileSize = fileSize,
            audioCodec = audioCodec,
            thumbnail = thumbnail
        )
    }

    /**
     * 解析文件大小
     *
     * @param context 上下文
     * @param uri 视频URI
     * @return 文件大小
     */
    private fun resolveFileSize(context: Context, uri: Uri): Long {
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                pfd.statSize.takeIf { it > 0 } ?: 0L
            } ?: 0L
        }.onFailure {
            Log.d("AudioPeel", "获取文件大小失败: ${it.message}")
        }.getOrDefault(0L)
    }

    /**
     * 提取视频缩略图
     *
     * @param retriever 媒体元数据提取器
     * @param durationMs 视频总时长毫秒
     * @return 缩略图
     */
    private fun extractThumbnail(retriever: MediaMetadataRetriever, durationMs: Long): Bitmap? {
        // 获取帧时间
        val frameTimeUs = if (durationMs >= 1000L) 1_000_000L else 0L
        // 获取原始缩略图
        val original =
            retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return null
        // 计算缩略图目标尺寸
        val (targetW, targetH) = computeThumbnailSize(original.width, original.height)
        // 原图尺寸已足够小则直接返回
        if (original.width <= targetW && original.height <= targetH) return original
        // 缩放缩略图
        return original.scale(targetW, targetH).also {
            if (it !== original) original.recycle()
        }
    }

    /**
     * 计算缩略图目标尺寸
     *
     * @param width 原始宽度
     * @param height 原始高度
     * @return Pair(目标宽度, 目标高度)
     */
    private fun computeThumbnailSize(width: Int, height: Int): Pair<Int, Int> {
        val longSide = maxOf(width, height)
        if (longSide <= THUMBNAIL_MAX_SIZE) return width to height
        val scale = THUMBNAIL_MAX_SIZE.toFloat() / longSide
        val targetW = (width * scale).toInt().coerceAtLeast(1)
        val targetH = (height * scale).toInt().coerceAtLeast(1)
        return targetW to targetH
    }

    /**
     * 选择输出格式
     *
     * @param format 输出格式
     */
    fun selectFormat(format: OutputFormat) {
        _selectedFormat.value = format
    }

    /**
     * 提取音频
     *
     * @param context 上下文
     */
    fun extractAudio(context: Context) {
        // 获取全局Application上下文
        val appContext = context.applicationContext
        val uri = _selectedUri.value ?: return
        if (_state.value is ExtractionState.Processing) return
        // 获取当前选定的输出格式
        val format = _selectedFormat.value
        cancelRequested = false
        lastProgressUpdate = 0L
        currentSessionId = null
        _state.value = ExtractionState.Processing(0f)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    // 构建输出路径：直接写入公共 Music/AudioExtractor 目录（已具备所有文件访问权限）
                    val baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                    val outDir = File(baseDir, "AudioExtractor")
                    if (!outDir.exists()) outDir.mkdirs()
                    // 使用视频原始文件名（不带扩展名）；解析失败回退时间戳
                    val baseName = resolveSourceBaseName(appContext, uri).ifBlank {
                        SimpleDateFormat(
                            "yyyyMMdd_HHmmss", Locale.getDefault()
                        ).format(Date())
                    }
                    // 同名文件追加 _1/_2 序号，不覆盖历史文件
                    var outFile = File(outDir, "$baseName.${format.extension}")
                    var index = 1
                    while (outFile.exists()) {
                        outFile = File(outDir, "${baseName}_$index.${format.extension}")
                        index++
                    }
                    val outPath = outFile.absolutePath
                    // 使用Android原生API获取媒体信息
                    var totalDurationMs = 0L
                    // 获取时长
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(appContext, uri)
                        totalDurationMs = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_DURATION
                        )?.toLongOrNull() ?: 0L
                    } catch (e: Exception) {
                        Log.w("AudioPeel", "获取时长失败: ${e.message}", e)
                    } finally {
                        runCatching { retriever.release() }.onFailure {
                            Log.w(
                                "AudioPeel", "释放 MediaMetadataRetriever 失败", it
                            )
                        }
                    }
                    // 将 content URI 转为 FFmpeg 可读的 SAF 输入参数
                    val safInput = FFmpegKitConfig.getSafParameterForRead(appContext, uri)
                    // 首跑：ffmpeg 直接转码（带容错，尽量跳过损坏帧）
                    val cmd = buildEncodeCommand(safInput, outPath, format)
                    // 执行异步提取
                    Log.d("AudioPeel", "FFmpeg命令: $cmd")
                    val session = FFmpegKit.executeAsync(cmd, { currentSession ->
                        // 完成回调
                        val returnCode = currentSession.returnCode
                        val cancelled = cancelRequested || ReturnCode.isCancel(returnCode)
                        currentSessionId = null
                        cancelRequested = false
                        if (cancelled) {
                            if (outFile.exists()) {
                                outFile.delete()
                            }
                            _state.value = ExtractionState.Cancelled
                        } else if (ReturnCode.isSuccess(returnCode)) {
                            _state.value = ExtractionState.Success(outPath)
                        } else {
                            val logs = currentSession.allLogsAsString
                            Log.e("AudioPeel", "FFmpeg Error $returnCode: $logs")
                            if (outFile.exists()) {
                                // 删除生成的不完整缓存文件
                                outFile.delete()
                            }
                            // native 解码器无法解析该音轨时，切换系统解码器(MediaCodec)兜底
                            viewModelScope.launch(Dispatchers.IO) {
                                if (cancelRequested) {
                                    if (outFile.exists()) outFile.delete()
                                    _state.value = ExtractionState.Cancelled
                                    return@launch
                                }
                                // 兜底阶段保持处理中状态并回传进度
                                _state.value = ExtractionState.Processing(0.5f)
                                val fallbackOk = runCatching {
                                    fallbackViaSystemDecoder(
                                        appContext,
                                        uri,
                                        outFile,
                                        outPath,
                                        format,
                                        totalDurationMs
                                    ) { p ->
                                        if (!cancelRequested) {
                                            _state.value = ExtractionState.Processing(p)
                                        }
                                    }
                                }.getOrDefault(false)
                                if (cancelRequested) {
                                    if (outFile.exists()) outFile.delete()
                                    _state.value = ExtractionState.Cancelled
                                } else if (fallbackOk) {
                                    _state.value = ExtractionState.Success(outPath)
                                } else {
                                    // 透出 ffmpeg 错误摘要便于排查
                                    val brief = logs.lineSequence()
                                        .firstOrNull { it.contains("Error", ignoreCase = true) }
                                        ?.take(200)
                                        ?: logs.take(200)
                                    _state.value = ExtractionState.Error(message = brief)
                                }
                            }
                        }
                    }, { _ -> }, { statistics ->
                        // 进度回调
                        if (totalDurationMs > 0) {
                            val now = System.currentTimeMillis()
                            if (now - lastProgressUpdate >= 200) {
                                lastProgressUpdate = now
                                val timeInMilliseconds = statistics.time
                                if (timeInMilliseconds > 0) {
                                    val progress =
                                        (timeInMilliseconds.toFloat() / totalDurationMs.toFloat()).coerceIn(
                                            0f, 1f
                                        )
                                    _state.value = ExtractionState.Processing(progress)
                                }
                            }
                        }
                    })
                    currentSessionId = session.sessionId
                } catch (e: Exception) {
                    currentSessionId = null
                    if (cancelRequested) {
                        cancelRequested = false
                        _state.value = ExtractionState.Cancelled
                    } else {
                        _state.value = ExtractionState.Error(
                            message = e.message,
                            messageResId = if (e.message == null) R.string.unknown_error else null
                        )
                    }
                }
            }
        }
    }

    /**
     * 校验产出文件是否可被媒体框架读取且包含有效音频时长。
     * 容器头正常但音频帧损坏的文件，也应在此被拦截，避免误判成功。
     *
     * @param expectedDurationMs 源视频时长（毫秒），用于判断音频是否严重残缺；0 表示不做下限比对
     * @return true 表示文件可读取且时长有效
     */
    private fun validateOutputFile(file: File, expectedDurationMs: Long): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
            val minDuration = if (expectedDurationMs > 0) (expectedDurationMs * 5 / 100) else 1000L
            val valid = durationMs > minDuration
            Log.d(
                "AudioPeel", "产出校验: ${file.name}, size=${file.length()}, duration=${durationMs}ms, 有效=$valid"
            )
            valid
        } catch (e: Exception) {
            Log.w("AudioPeel", "产出校验读取失败: ${e.message}", e)
            false
        } finally {
            runCatching { retriever.release() }.onFailure {
                Log.w("AudioPeel", "释放校验 retriever 失败", it)
            }
        }
    }

    /**
     * 构造 ffmpeg 转码命令。
     *
     * 统一强制规格：16bit / 48kHz / 双声道；输入可为 SAF 参数或本地 PCM WAV。
     * native aac 编码器只接受 fltp、libmp3lame 固定 s16，均不显式指定 -sample_fmt，
     * 由 ffmpeg 自动完成采样格式转换，16bit 由编码器内部保证。
     *
     * @param input ffmpeg 输入（SAF 只读参数或本地文件路径）
     * @param outPath 输出文件绝对路径
     * @param format 输出格式
     */
    private fun buildEncodeCommand(
        input: String,
        outPath: String,
        format: OutputFormat
    ): String {
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        val base = "-y -nostdin -err_detect ignore_err -i $input -vn -threads $threads"
        return when (format) {
            // MP3：16bit 48kHz 320kbps 固定比特率 双声道
            OutputFormat.MP3 ->
                "$base -c:a libmp3lame -b:a 320k -ar 48000 -ac 2 \"$outPath\""
            // AAC：16bit 48kHz 192kbps 双声道
            OutputFormat.M4A ->
                "$base -c:a aac -b:a 192k -ar 48000 -ac 2 -f mp4 -movflags +faststart \"$outPath\""
            // WAV：16bit 48kHz 双声道 PCM
            OutputFormat.WAV ->
                "$base -c:a pcm_s16le -ar 48000 -ac 2 \"$outPath\""
            // FLAC：16bit 48kHz 双声道 压缩等级5
            OutputFormat.FLAC ->
                "$base -c:a flac -sample_fmt s16 -ar 48000 -ac 2 -compression_level 5 \"$outPath\""
        }
    }

    /**
     * 系统解码器兜底：MediaCodec 先把音轨解成 PCM WAV，再由 ffmpeg 编码为目标格式。
     *
     * @param expectedDurationMs 源时长（毫秒），用于产出完整性校验
     * @param onProgress 解码/编码进度回调（0f~1f）
     * @return true 表示兜底产出了有效输出文件
     */
    private fun fallbackViaSystemDecoder(
        context: Context,
        uri: Uri,
        outFile: File,
        outPath: String,
        format: OutputFormat,
        expectedDurationMs: Long,
        onProgress: (Float) -> Unit
    ): Boolean {
        val tmpWav = File(context.cacheDir, "fallback_${System.currentTimeMillis()}.wav")
        return try {
            // 1. 系统解码器解出 16bit PCM（解码进度映射到 0.05~0.7 区间）
            val decoded = PcmDecoder.decodeToWav(context, uri, tmpWav) { p ->
                onProgress(0.05f + p * 0.65f)
            }
            if (!decoded) {
                Log.w("AudioPeel", "兜底：系统解码器未产出有效 PCM")
                return false
            }
            if (!tmpWav.exists() || tmpWav.length() <= 44) return false
            onProgress(0.75f)
            // 2. ffmpeg 将 PCM WAV 重编码为目标格式（重采样/声道转换在此完成）
            val session = FFmpegKit.execute(buildEncodeCommand(tmpWav.absolutePath, outPath, format))
            val ok = ReturnCode.isSuccess(session.returnCode)
            if (!ok) {
                Log.e("AudioPeel", "兜底二次编码失败: returnCode=${session.returnCode}, log=${session.allLogsAsString}")
                return false
            }
            onProgress(0.95f)
            // 3. 产出可解码性校验：文件存在、非空且能被媒体框架读到有效时长
            val valid = validateOutputFile(outFile, expectedDurationMs)
            if (!valid) {
                Log.w("AudioPeel", "兜底产出文件无效，已删除: ${outFile.absolutePath}")
                if (outFile.exists()) outFile.delete()
                return false
            }
            true
        } catch (e: Exception) {
            Log.e("AudioPeel", "兜底转码失败: ${e.message}", e)
            false
        } finally {
            runCatching { tmpWav.delete() }
        }
    }

    /* 取消提取 */
    fun cancelExtraction() {
        if (_state.value !is ExtractionState.Processing) return
        cancelRequested = true
        val sessionId = currentSessionId
        if (sessionId != null) {
            FFmpegKit.cancel(sessionId)
        } else {
            FFmpegKit.cancel()
        }
    }

    /* ViewModel销毁时取消提取 */
    override fun onCleared() {
        super.onCleared()
        cancelExtraction()
        // 释放缩略图内存
        _videoMetadata.value?.thumbnail?.let { bitmap ->
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        _videoMetadata.value = null
    }

    private companion object {
        const val THUMBNAIL_MAX_SIZE = 1280
    }
}
