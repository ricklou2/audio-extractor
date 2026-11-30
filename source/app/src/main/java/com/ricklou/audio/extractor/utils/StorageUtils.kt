package com.ricklou.audio.extractor.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.core.content.FileProvider
import com.ricklou.audio.extractor.R
import java.io.File

/**
 * 音频输出目录（公共 Music/AudioExtractor）
 *
 * @return 输出目录
 */
fun audioOutputDir(): File {
    val baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
    val dir = File(baseDir, "AudioExtractor")
    if (!dir.exists()) dir.mkdirs()
    return dir
}

/**
 * 从源视频 URI 解析文件名（不带扩展名）
 *
 * content://（第三方分享/打开）通过 ContentResolver 查询 DISPLAY_NAME；
 * file://（应用内文件浏览器）直接取路径段文件名。
 *
 * @param context 上下文
 * @param uri 源视频 URI
 * @return 不带扩展名的原始文件名；解析失败返回空串
 */
fun resolveSourceBaseName(context: Context, uri: Uri): String {
    return try {
        val displayName: String? = if (uri.scheme == "content") {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        } else {
            uri.lastPathSegment
        }
        if (displayName.isNullOrBlank()) return ""
        // 去掉扩展名；点开头的隐藏文件（如 .nomedia）保留原名
        val dot = displayName.lastIndexOf('.')
        val base = if (dot > 0) displayName.substring(0, dot) else displayName
        base.trim().takeIf { it.isNotEmpty() } ?: ""
    } catch (e: Exception) {
        ""
    }
}

/**
 * 分享文件
 *
 * @param context 上下文
 * @param file 要分享的文件
 * @param customName 自定义文件名
 */
fun shareFile(context: Context, file: File, customName: String) {
    try {
        // 分享前校验文件存在且非空，避免把损坏/缺失文件送出
        if (!file.exists() || file.length() <= 0L) {
            Toast.makeText(
                context, context.getString(R.string.toast_share_file_missing), Toast.LENGTH_SHORT
            ).show()
            return
        }
        val finalName = customName.takeIf { it.endsWith(".${file.extension}") }
            ?: "$customName.${file.extension}"
        var fileToShare = file
        if (file.name != finalName) {
            val renamedFile = File(file.parent, finalName)
            file.copyTo(renamedFile, overwrite = true)
            fileToShare = renamedFile
        }
        // 处理Android Q及以上版本的文件分享
        val uri =
            FileProvider.getUriForFile(context, "${context.packageName}.provider", fileToShare)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(
                intent, context.getString(R.string.share_audio_title)
            )
        )
    } catch (e: Exception) {
        e.printStackTrace()
        Toast.makeText(
            context, context.getString(R.string.toast_share_file_missing), Toast.LENGTH_SHORT
        ).show()
    }
}

/**
 * 打开音频输出文件夹
 *
 * @param context 上下文
 */
fun openMusicFolder(context: Context) {
    val outDir = audioOutputDir()
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // 优先打开 Music/AudioExtractor 目录；文档索引未就绪时回退到 Music 根目录
            val targetIds = listOf(
                "primary:${Environment.DIRECTORY_MUSIC}/AudioExtractor",
                "primary:${Environment.DIRECTORY_MUSIC}"
            )
            for (docId in targetIds) {
                val musicUri = DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", docId
                )
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(musicUri, "vnd.android.document/directory")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (intent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(intent)
                    return
                }
            }
            Toast.makeText(
                context, context.getString(R.string.toast_cannot_open_folder), Toast.LENGTH_SHORT
            ).show()
        } else {
            if (!outDir.exists()) outDir.mkdirs()
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.fromFile(outDir), "resource/folder")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    } catch (e: Exception) {
        e.printStackTrace()
        Toast.makeText(
            context, context.getString(R.string.toast_cannot_open_folder), Toast.LENGTH_SHORT
        ).show()
    }
}
