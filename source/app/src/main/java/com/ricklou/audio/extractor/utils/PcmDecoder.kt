package com.ricklou.audio.extractor.utils

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 系统解码器兜底解码工具。
 *
 * 当 ffmpeg-kit 内置的 native AAC 解码器无法解析不规范/损坏的音轨时，
 * 使用 Android 系统 MediaCodec 解码为 16bit PCM WAV，再交给 ffmpeg 重编码为目标格式。
 */
object PcmDecoder {

    private const val TAG = "AudioPeel"
    private const val TIMEOUT_US = 10_000L

    /**
     * 将 [uri] 中的音频轨解码为 16bit PCM WAV 写入 [outWav]。
     *
     * @param onProgress 解码进度回调（0f~1f），用于界面进度展示
     * @return true 表示成功产出有效 WAV；false 表示系统解码器也无法解码
     */
    fun decodeToWav(
        context: Context,
        uri: Uri,
        outWav: File,
        onProgress: (Float) -> Unit = {}
    ): Boolean {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var raf: RandomAccessFile? = null
        var channels = 1
        var sampleRate = 44100
        var pcmEncoding = android.media.AudioFormat.ENCODING_PCM_16BIT
        var pcmBytes = 0L

        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = selectAudioTrack(extractor)
            if (trackIndex < 0) {
                Log.w(TAG, "兜底解码：未找到音频轨")
                return false
            }
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return false
            extractor.selectTrack(trackIndex)

            channels = try { format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) } catch (e: Exception) { 1 }
            sampleRate = try { format.getInteger(MediaFormat.KEY_SAMPLE_RATE) } catch (e: Exception) { 44100 }
            val sourceDurationUs = try {
                format.getLong(MediaFormat.KEY_DURATION)
            } catch (e: Exception) { 0L }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            raf = RandomAccessFile(outWav, "rw")
            raf.setLength(0)
            // 先写 44 字节占位 WAV 头，PCM 写完后回填长度
            raf.write(ByteArray(44))

            val bufferInfo = MediaCodec.BufferInfo()
            var inputEos = false

            while (true) {
                if (!inputEos) {
                    val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val inBuffer = codec.getInputBuffer(inIndex) ?: continue
                        val sampleSize = extractor.readSampleData(inBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inIndex, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEos = true
                        } else {
                            val pts = extractor.sampleTime
                            codec.queueInputBuffer(inIndex, 0, sampleSize, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                when (outIndex) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputEos) break
                    }
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        channels = try { outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) } catch (e: Exception) { channels }
                        sampleRate = try { outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) } catch (e: Exception) { sampleRate }
                        pcmEncoding = try {
                            outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } catch (e: Exception) {
                            android.media.AudioFormat.ENCODING_PCM_16BIT
                        }
                        Log.d(
                            TAG, "兜底解码输出格式: channels=$channels, sampleRate=$sampleRate, encoding=$pcmEncoding"
                        )
                    }
                    else -> {
                        val outBuffer = codec.getOutputBuffer(outIndex)
                        if (outBuffer != null && bufferInfo.size > 0) {
                            outBuffer.position(bufferInfo.offset)
                            outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            pcmBytes += writePcm(raf, outBuffer, pcmEncoding)
                            // 按当前帧时间回调解码进度
                            if (sourceDurationUs > 1_000L) {
                                val pts = bufferInfo.presentationTimeUs
                                if (pts > 0L) {
                                    onProgress((pts.toFloat() / sourceDurationUs.toFloat()).coerceIn(0f, 0.95f))
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }

            if (pcmBytes <= 0) {
                Log.w(TAG, "兜底解码：未产出任何 PCM 数据")
                return false
            }
            // 防御性校正：声道与采样率必须落在合法范围，避免写出错误 WAV 头
            channels = channels.coerceIn(1, 2)
            if (sampleRate <= 0) sampleRate = 44100
            // 完整性校验：解出时长不足源时长 90% 视为解码不完整，不产出残缺文件
            if (sourceDurationUs > 1_000_000L) {
                val pcmDurationUs = pcmDurationUs(pcmBytes, sampleRate, channels)
                if (pcmDurationUs < sourceDurationUs * 9 / 10) {
                    Log.w(
                        TAG,
                        "兜底解码不完整: 源 ${sourceDurationUs}us, 解出 ${pcmDurationUs}us, channels=$channels, sampleRate=$sampleRate, pcmBytes=$pcmBytes"
                    )
                    return false
                }
            }
            writeWavHeader(raf, channels, sampleRate, pcmBytes)
            Log.d(TAG, "兜底解码完成: channels=$channels, sampleRate=$sampleRate, pcmBytes=$pcmBytes")
            onProgress(1f)
            return true
        } catch (e: Exception) {
            Log.e(TAG, "兜底解码失败: ${e.message}", e)
            return false
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            runCatching { raf?.close() }
            if (pcmBytes <= 0 && outWav.exists()) outWav.delete()
        }
    }

    /**
     * 估算 PCM 字节数对应的时长（微秒）
     */
    private fun pcmDurationUs(pcmBytes: Long, sampleRate: Int, channels: Int): Long {
        val bytesPerSecond = sampleRate.toLong() * channels * 2
        if (bytesPerSecond <= 0) return 0L
        return pcmBytes * 1_000_000L / bytesPerSecond
    }

    /**
     * 选中第一条音频轨
     */
    private fun selectAudioTrack(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return -1
    }

    /**
     * 把解码后的 buffer 写入文件；FLOAT32 转 16bit PCM，其余按 16bit 原样写。
     *
     * @return 写入的字节数
     */
    private fun writePcm(
        raf: RandomAccessFile,
        buffer: ByteBuffer,
        encoding: Int
    ): Long {
        val start = buffer.position()
        val remaining = buffer.remaining()
        if (remaining <= 0) return 0L
        var written = 0L

        if (encoding == android.media.AudioFormat.ENCODING_PCM_FLOAT) {
            // FLOAT32 -> signed 16bit
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            val floats = remaining / 4
            repeat(floats) {
                val v = buffer.float
                val s = (v.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                raf.writeShort(s.toInt())
                written += 2
            }
        } else {
            // 默认为 PCM_16BIT，按小端原样落盘
            val bytes = ByteArray(remaining)
            buffer.get(bytes)
            raf.write(bytes)
            written = remaining.toLong()
        }
        buffer.position(start)
        return written
    }

    /**
     * 回填 44 字节标准 PCM WAV 头
     */
    private fun writeWavHeader(
        raf: RandomAccessFile,
        channels: Int,
        sampleRate: Int,
        pcmBytes: Long
    ) {
        raf.seek(0)
        val dataSize = pcmBytes
        val riffSize = 36 + dataSize
        val blockAlign = channels * 2
        val byteRate = sampleRate * blockAlign

        raf.writeBytes("RIFF")
        raf.writeIntLE(riffSize.toInt())
        raf.writeBytes("WAVE")
        raf.writeBytes("fmt ")
        raf.writeIntLE(16)                       // PCM chunk 大小
        raf.writeShortLE(1)                       // PCM format tag
        raf.writeShortLE(channels)
        raf.writeIntLE(sampleRate)
        raf.writeIntLE(byteRate)
        raf.writeShortLE(blockAlign)
        raf.writeShortLE(16)                      // bits per sample
        raf.writeBytes("data")
        raf.writeIntLE(dataSize.toInt())
    }

    private fun RandomAccessFile.writeIntLE(v: Int) {
        write(v and 0xFF)
        write((v shr 8) and 0xFF)
        write((v shr 16) and 0xFF)
        write((v shr 24) and 0xFF)
    }

    private fun RandomAccessFile.writeShortLE(v: Int) {
        write(v and 0xFF)
        write((v shr 8) and 0xFF)
    }
}
