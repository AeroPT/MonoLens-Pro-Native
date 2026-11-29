package com.monolens.nativepro

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.monolens.nativepro.ui.screens.CameraScreen
import com.monolens.nativepro.ui.screens.GalleryScreen
import com.monolens.nativepro.ui.theme.MonoLensTheme
import com.monolens.nativepro.viewmodel.MonoCameraViewModel

class MainActivity : ComponentActivity() {

    private val vm: MonoCameraViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.onPermissionResult(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())

        val alreadyGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        vm.onPermissionResult(alreadyGranted)
        if (!alreadyGranted) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }

        setContent {
            MonoLensTheme {
                val showGallery by vm.showGallery.collectAsState()
                val photos by vm.photos.collectAsState()
                val lang by vm.lang.collectAsState()
                val strings by vm.strings.collectAsState()
                val toastMessage by vm.toastMessage.collectAsState()

                if (showGallery) {
                    BackHandler { vm.closeGallery() }
                    GalleryScreen(
                        photos = photos,
                        lang = lang,
                        strings = strings,
                        toastMessage = toastMessage,
                        onToggleLang = { vm.toggleLang() },
                        onBack = { vm.closeGallery() },
                        onDeletePhotos = { ids -> vm.deletePhotos(ids) },
                        onExportSingle = { p, dng -> vm.exportSingle(p, dng) },
                        onExportBatch = { list, mode, onProg -> vm.exportBatch(list, mode, onProg) },
                        onOpenInSnapseed = { p, fmt -> vm.openInSnapseed(p, fmt) },
                        onSaveEditedCopy = { p, s -> vm.saveEditedCopy(p, s) }
                    )
                } else {
                    CameraScreen(
                        vm = vm,
                        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    override fun onPause() {
        vm.onPause()
        super.onPause()
    }
}
