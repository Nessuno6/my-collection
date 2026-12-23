package com.nessuno6.mycollection

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nessuno6.mycollection.capture.CaptureHelper
import com.nessuno6.mycollection.capture.ShortcutAnalyzeWorker
import com.nessuno6.mycollection.oneui.OneUiTheme
import com.nessuno6.mycollection.si.SystemIntelligenceClient
import com.nessuno6.mycollection.ui.CaptureModalMode
import com.nessuno6.mycollection.ui.MyCollectionRoot
import com.nessuno6.mycollection.ui.MyCollectionViewModel
import com.nessuno6.mycollection.ui.SubPage

class MainActivity : FragmentActivity() {

    private val vm: MyCollectionViewModel by viewModels()
    private var pendingCaptureRequest by mutableStateOf<CaptureModalMode?>(null)
    private var hasAudioPermission by mutableStateOf(false)

    private val siPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val siGranted = results[SystemIntelligenceClient.PERMISSION_ACCESS_INDEXED_FILES] == true
        vm.refreshSystemIntelligenceStatus(autoSyncIfEnabled = siGranted)
        if (siGranted) {
            vm.showToast("Connected to System Intelligence")
        } else {
            vm.showToast("Permission denied")
        }
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioPermission = granted
        if (granted) {
            pendingCaptureRequest = CaptureModalMode.VOICE_RECORD
        } else {
            vm.showToast("Microphone permission is needed for voice memos")
        }
    }

    private val startupPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.any { it }) {
            vm.refreshAll()
        }
    }

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            vm.saveMediaUri(
                uri = uri,
                isScreenshotHint = false,
                sourceAppName = "Gallery",
                isPrivate = vm.state.value.subPage == SubPage.PRIVATE_VAULT,
            )
        }
    }

    private val pickDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            vm.saveMediaUri(
                uri = uri,
                isScreenshotHint = false,
                sourceAppName = "Files",
                isPrivate = vm.state.value.subPage == SubPage.PRIVATE_VAULT,
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        refreshAudioPermissionState()
        handleIncomingIntent(intent)

        val mediaPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val missingStartupPerms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (ContextCompat.checkSelfPermission(this@MainActivity, mediaPerm) != PackageManager.PERMISSION_GRANTED) {
                add(mediaPerm)
            }
        }
        if (missingStartupPerms.isNotEmpty()) {
            startupPermissionsLauncher.launch(missingStartupPerms.toTypedArray())
        }

        setContent {
            OneUiTheme {
                val state by vm.state.collectAsStateWithLifecycle()

                // Apply FLAG_SECURE whenever viewing Private Collection
                LaunchedEffect(state.subPage, state.screenPrivacyInPrivateVault) {
                    val secure = state.subPage == SubPage.PRIVATE_VAULT && state.screenPrivacyInPrivateVault
                    if (secure) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                // Re-lock Private Collection & refresh System Intelligence status on lifecycle changes
                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_STOP -> vm.setPrivateVaultUnlocked(false)
                            Lifecycle.Event.ON_RESUME -> {
                                refreshAudioPermissionState()
                                vm.refreshAll()
                                vm.refreshSystemIntelligenceStatus(autoSyncIfEnabled = false)
                            }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                MyCollectionRoot(
                    vm = vm,
                    externalCaptureRequest = pendingCaptureRequest,
                    onConsumeExternalCapture = { pendingCaptureRequest = null },
                    hasAudioPermission = hasAudioPermission,
                    onRequestAudioPermission = {
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onRequestSiPermission = {
                        val mediaPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Manifest.permission.READ_MEDIA_IMAGES
                        } else {
                            Manifest.permission.READ_EXTERNAL_STORAGE
                        }
                        siPermissionLauncher.launch(
                            arrayOf(
                                SystemIntelligenceClient.PERMISSION_ACCESS_INDEXED_FILES,
                                mediaPerm,
                            ),
                        )
                    },
                    onPickImage = {
                        pickImageLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onPickDocument = {
                        pickDocumentLauncher.launch(arrayOf("application/pdf", "text/*", "audio/*", "image/*"))
                    },
                    onRequestBiometricUnlock = {
                        promptPrivateCollectionBiometrics()
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun refreshAudioPermissionState() {
        hasAudioPermission =
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val choiceItemId = intent.getStringExtra(ShortcutAnalyzeWorker.EXTRA_OFFLOAD_CHOICE_ITEM_ID).orEmpty()
        if (choiceItemId.isNotBlank()) {
            intent.removeExtra(ShortcutAnalyzeWorker.EXTRA_OFFLOAD_CHOICE_ITEM_ID)
            vm.refreshAll()
            vm.selectItem(choiceItemId)
            vm.openOffloadChoiceFor(listOf(choiceItemId))
            return
        }
        val sourcePkg = referrer?.host.orEmpty()
        val sourceApp = CaptureHelper.resolveAppName(this, sourcePkg)

        when (intent.action) {
            ACTION_QUICK_CAPTURE -> {
                pendingCaptureRequest = CaptureModalMode.HUB
            }
            ACTION_QUICK_VOICE -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    pendingCaptureRequest = CaptureModalMode.VOICE_RECORD
                } else {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            ACTION_QUICK_NOTE -> {
                pendingCaptureRequest = CaptureModalMode.NOTE_OR_LINK
            }
            ACTION_OPEN_PRIVATE -> {
                vm.openSubPage(SubPage.PRIVATE_VAULT)
                promptPrivateCollectionBiometrics()
            }
            Intent.ACTION_SEND -> {
                val type = intent.type.orEmpty()
                if (type.startsWith("text/")) {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                    val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
                    if (text.isNotBlank()) {
                        vm.saveSharedTextOrLink(
                            rawText = text,
                            subject = subject,
                            sourceAppName = sourceApp,
                            sourceAppPackage = sourcePkg,
                        )
                    }
                } else {
                    val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    if (streamUri != null) {
                        vm.saveMediaUri(
                            uri = streamUri,
                            isScreenshotHint = sourcePkg.contains("screenshot", ignoreCase = true) ||
                                sourcePkg.contains("smartcapture", ignoreCase = true),
                            sourceAppName = sourceApp,
                            sourceAppPackage = sourcePkg,
                        )
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris: List<Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                }
                uris.forEach { uri ->
                    vm.saveMediaUri(
                        uri = uri,
                        sourceAppName = sourceApp,
                        sourceAppPackage = sourcePkg,
                    )
                }
            }
        }
    }

    private fun promptPrivateCollectionBiometrics() {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val canAuth = BiometricManager.from(this).canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            vm.setPrivateVaultUnlocked(true)
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    vm.setPrivateVaultUnlocked(true)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    vm.showToast(errString.toString())
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Private Collection")
            .setSubtitle("Verify your identity to view hidden screenshots, notes, and files")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    companion object {
        const val ACTION_QUICK_CAPTURE = "com.nessuno6.mycollection.ACTION_QUICK_CAPTURE"
        const val ACTION_QUICK_VOICE = "com.nessuno6.mycollection.ACTION_QUICK_VOICE"
        const val ACTION_QUICK_NOTE = "com.nessuno6.mycollection.ACTION_QUICK_NOTE"
        const val ACTION_OPEN_PRIVATE = "com.nessuno6.mycollection.ACTION_OPEN_PRIVATE"
    }
}
