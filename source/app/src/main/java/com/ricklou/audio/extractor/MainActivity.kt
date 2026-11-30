package com.ricklou.audio.extractor

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ricklou.audio.extractor.ui.components.ExtractionResultSection
import com.ricklou.audio.extractor.ui.components.FileBrowserScreen
import com.ricklou.audio.extractor.ui.components.FormatSelectorSection
import com.ricklou.audio.extractor.ui.components.FullscreenThumbnailOverlay
import com.ricklou.audio.extractor.ui.components.StoragePermissionBanner
import com.ricklou.audio.extractor.ui.components.VideoSelectorCard
import com.ricklou.audio.extractor.ui.theme.AudioPeelTheme
import com.ricklou.audio.extractor.utils.openMusicFolder
import com.ricklou.audio.extractor.utils.shareFile

/**
 * 主活动
 *
 * @author tianxing
 */
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    // 第三方分享导入的待处理 URI（Compose 可观察）
    private val pendingShareUri = mutableStateOf<Uri?>(null)
    // 存储权限状态（Compose 可观察）
    private val storageGranted = mutableStateOf(false)
    // 防止从授权页返回后无限循环弹授权
    private var permissionPromptRequested = false

    private val writePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        permissionPromptRequested = false
        // 处理第三方应用分享导入
        handleShareIntent(intent)
        setContent {
            AudioPeelTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background
                ) {
                    AudioExtractorApp(
                        viewModel = viewModel,
                        pendingShareUri = pendingShareUri,
                        storageGranted = storageGranted,
                        onRequestStoragePermission = { requestStoragePermission() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        storageGranted.value = hasStoragePermission(this)
        // 每次进入检查：未授予且本轮未弹过授权则再次请求
        if (!storageGranted.value && !permissionPromptRequested) {
            permissionPromptRequested = true
            requestStoragePermission()
        }
    }

    /**
     * 解析第三方应用打开/分享视频的意图（ACTION_VIEW / ACTION_SEND / ACTION_SEND_MULTIPLE）
     *
     * 仅支持单选：多选时提示不支持并退出
     */
    private fun handleShareIntent(intent: Intent?) {
        val action = intent?.action
        // "打开方式"直接打开视频
        if (action == Intent.ACTION_VIEW) {
            intent.data?.let { pendingShareUri.value = it }
            return
        }
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return
        val uris = when {
            action == Intent.ACTION_SEND_MULTIPLE -> {
                intent.clipData?.let { clip ->
                    (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                }.orEmpty()
            }
            else -> listOfNotNull(
                getStreamUri(intent)
                    ?: intent.clipData?.getItemAt(0)?.uri
            )
        }
        if (uris.size > 1) {
            Toast.makeText(this, R.string.multi_select_unsupported, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        uris.firstOrNull()?.let { pendingShareUri.value = it }
    }

    @Suppress("DEPRECATION")
    private fun getStreamUri(intent: Intent): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    /**
     * 请求所有文件访问权限
     *
     * Android 11+：跳转系统设置页授予 MANAGE_EXTERNAL_STORAGE
     * Android 10 及以下：运行时请求 WRITE_EXTERNAL_STORAGE（配合 requestLegacyExternalStorage）
     */
    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (e: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (ex: Exception) {
                    Toast.makeText(
                        this, R.string.storage_permission_required, Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else {
            if (ContextCompat.checkSelfPermission(
                    this, Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }

    companion object {
        /**
         * 是否已具备存储权限
         *
         * @param context 上下文
         */
        fun hasStoragePermission(context: android.content.Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
    }
}

/**
 * 音频提取应用主入口
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioExtractorApp(
    viewModel: MainViewModel = viewModel(),
    pendingShareUri: MutableState<Uri?> = remember { mutableStateOf<Uri?>(null) },
    storageGranted: State<Boolean> = remember { mutableStateOf(true) },
    onRequestStoragePermission: () -> Unit = {},
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val selectedUri by viewModel.selectedUri.collectAsState()
    val selectedFormat by viewModel.selectedFormat.collectAsState()
    val videoMetadata by viewModel.videoMetadata.collectAsState()
    var fullscreenThumbnail by remember { mutableStateOf<Bitmap?>(null) }
    var showFileBrowser by remember { mutableStateOf(false) }

    // 第三方分享导入：收到 URI 即导入
    LaunchedEffect(pendingShareUri.value) {
        val uri = pendingShareUri.value
        if (uri != null) {
            viewModel.selectVideo(context, uri)
            pendingShareUri.value = null
        }
    }

    // 应用主布局
    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 存储权限提示条
                if (!storageGranted.value) {
                    StoragePermissionBanner(onClick = onRequestStoragePermission)
                    Spacer(modifier = Modifier.height(8.dp))
                }
                // 视频选择卡片（点击打开应用内文件浏览器）
                VideoSelectorCard(
                    isSelected = selectedUri != null,
                    videoMetadata = videoMetadata,
                    onSelectClick = { showFileBrowser = true },
                    onThumbnailClick = { bitmap ->
                        fullscreenThumbnail = bitmap
                    })
                Spacer(modifier = Modifier.height(10.dp))
                // 输出格式与提取控制
                FormatSelectorSection(
                    visible = selectedUri != null,
                    selectedFormat = selectedFormat,
                    extractionState = state,
                    onFormatSelect = { viewModel.selectFormat(it) },
                    onExtractClick = { viewModel.extractAudio(context) },
                    onCancelClick = { viewModel.cancelExtraction() })
                Spacer(modifier = Modifier.height(10.dp))
                // 提取结果（转换完成即已自动保存，无保存按钮）
                ExtractionResultSection(
                    extractionState = state,
                    onShareClick = { file, name -> shareFile(context, file, name) },
                    onOpenFolderClick = { openMusicFolder(context) })
            }
        }
        // 应用内文件浏览器
        if (showFileBrowser) {
            FileBrowserScreen(
                initialDirectory = Environment.getExternalStorageDirectory(),
                onFileSelected = { file ->
                    showFileBrowser = false
                    viewModel.selectVideo(context, Uri.fromFile(file))
                },
                onDismiss = { showFileBrowser = false }
            )
        }
        // 全屏缩略图预览
        fullscreenThumbnail?.let { bitmap ->
            FullscreenThumbnailOverlay(
                bitmap = bitmap,
                onDismiss = { fullscreenThumbnail = null }
            )
        }
    }
}
