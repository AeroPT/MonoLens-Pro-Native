package com.monolens.nativepro.media

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object MediaExporter {

    private const val SNAPSEED_PACKAGE = "com.niksoftware.snapseed"

    suspend fun saveFileToAndroidGallery(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String,
        dateTakenMs: Long? = null
    ): Uri = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || !sourceFile.isFile) {
            throw IllegalStateException("SOURCE_FILE_NOT_FOUND")
        }

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            if (dateTakenMs != null && dateTakenMs > 0L) {
                put(MediaStore.Images.Media.DATE_TAKEN, dateTakenMs)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/MonoLensPro")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val itemUri = resolver.insert(collection, values)
            ?: throw IllegalStateException("MEDIASTORE_INSERT_FAILED")

        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, bufferSize = 65536)
                }
                out.flush()
            } ?: throw IllegalStateException("MEDIASTORE_STREAM_NULL")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val publish = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(itemUri, publish, null, null)
            }
            itemUri
        } catch (t: Throwable) {
            resolver.delete(itemUri, null, null)
            throw t
        }
    }

    suspend fun openInSnapseed(
        context: Context,
        sourceFile: File,
        shareFileName: String,
        mimeType: String
    ) = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || !sourceFile.isFile) {
            throw IllegalStateException("SOURCE_FILE_NOT_FOUND")
        }

        val shareDir = File(context.cacheDir, "snapseed_share").apply { mkdirs() }
        shareDir.listFiles()?.forEach { old -> if (old.isFile) old.delete() }

        val safeName = shareFileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outFile = File(shareDir, safeName)
        FileInputStream(sourceFile).use { input ->
            FileOutputStream(outFile).use { out ->
                input.copyTo(out, bufferSize = 65536)
                out.flush()
            }
        }

        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )

        context.grantUriPermission(
            SNAPSEED_PACKAGE,
            contentUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )

        withContext(Dispatchers.Main) {
            val editIntent = Intent(Intent.ACTION_EDIT).apply {
                setDataAndType(contentUri, mimeType)
                setPackage(SNAPSEED_PACKAGE)
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK
                )
            }
            try {
                context.startActivity(editIntent)
            } catch (_: ActivityNotFoundException) {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    setPackage(SNAPSEED_PACKAGE)
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
                    )
                }
                try {
                    context.startActivity(sendIntent)
                } catch (_: ActivityNotFoundException) {
                    throw IllegalStateException("SNAPSEED_NOT_INSTALLED")
                }
            }
        }
    }
}
