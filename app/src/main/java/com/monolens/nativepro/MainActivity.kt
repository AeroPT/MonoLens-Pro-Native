package com.monolens.nativepro

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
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
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val cameraGranted = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val fineGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = results[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        vm.onPermissionResult(cameraGranted)
        vm.onLocationPermissionResult(fineGranted || coarseGranted)
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val fineGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = results[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        vm.onLocationPermissionResult(fineGranted || coarseGranted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())

        val alreadyCameraGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        val alreadyLocationGranted =
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        vm.onPermissionResult(alreadyCameraGranted)
        vm.onLocationPermissionResult(alreadyLocationGranted)

        if (!alreadyCameraGranted) {
            val permsToRequest = if (vm.gpsEnabled.value && !alreadyLocationGranted) {
                arrayOf(
                    Manifest.permission.CAMERA,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            } else {
                arrayOf(Manifest.permission.CAMERA)
            }
            permissionLauncher.launch(permsToRequest)
        }

        setContent {
            MonoLensTheme {
                val showGallery by vm.showGallery.collectAsState()
                val photos by vm.photos.collectAsState()
                val lang by vm.lang.collectAsState()
                val strings by vm.strings.collectAsState()
                val toastMessage by vm.toastMessage.collectAsState()
                val processingBurstId by vm.processingBurstId.collectAsState()
                val singleBurstProgress by vm.singleBurstProgress.collectAsState()
                val burstQueueProgress by vm.burstQueueProgress.collectAsState()
                val levelOrientation by vm.levelOrientation.collectAsState()

                if (showGallery) {
                    BackHandler { vm.closeGallery() }
                    GalleryScreen(
                        photos = photos,
                        lang = lang,
                        strings = strings,
                        toastMessage = toastMessage,
                        processingBurstId = processingBurstId,
                        singleBurstProgress = singleBurstProgress,
                        burstQueueProgress = burstQueueProgress,
                        deviceRotationDeg = levelOrientation.deviceRotationDeg,
                        onToggleLang = { vm.toggleLang() },
                        onBack = { vm.closeGallery() },
                        onDeletePhotos = { ids -> vm.deletePhotos(ids) },
                        onExportSingle = { p, target -> vm.exportSingle(p, target) },
                        onExportBatch = { list, mode, onProg -> vm.exportBatch(list, mode, onProg) },
                        onOpenInSnapseed = { p, fmt -> vm.openInSnapseed(p, fmt) },
                        onSaveEditedCopy = { p, s -> vm.saveEditedCopy(p, s) },
                        onProcessSingleBurst = { id, scale -> vm.processSingleBurst(id, overrideScale = scale) },
                        onProcessAllPendingBursts = { vm.processAllPendingBursts() }
                    )
                } else {
                    CameraScreen(
                        vm = vm,
                        onRequestPermission = {
                            val perms = if (vm.gpsEnabled.value) {
                                arrayOf(
                                    Manifest.permission.CAMERA,
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            } else {
                                arrayOf(Manifest.permission.CAMERA)
                            }
                            permissionLauncher.launch(perms)
                        },
                        onRequestLocationPermission = {
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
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

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            !vm.showGallery.value &&
            vm.hasCameraPermission.value
        ) {
            if (event?.repeatCount == 0) {
                vm.onShutterPressed()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            !vm.showGallery.value &&
            vm.hasCameraPermission.value
        ) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }
}
