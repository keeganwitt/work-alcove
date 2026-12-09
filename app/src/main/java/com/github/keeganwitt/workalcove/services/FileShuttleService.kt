package com.github.keeganwitt.workalcove.services

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.media.MediaScannerConnection
import android.media.ThumbnailUtils
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.webkit.MimeTypeMap
import com.github.keeganwitt.workalcove.util.CrossProfileDocumentsProvider
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.WorkAlcoveApplication
import com.github.keeganwitt.workalcove.util.Utility
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.max

// A service to forward file information across the profile boundary
class FileShuttleService : Service() {
    // Periodic task to stop the service when idle.
    // This service does not need to persist.
    private val mSuicideTask = Runnable { this.suicide() }
    private val mHandler = Handler(Looper.getMainLooper())
    private val mStub: IFileShuttleService.Stub =
        object : IFileShuttleService.Stub() {
            override fun ping() {
                // Dummy method
                resetSuicideTask()
            }

            override fun loadFiles(path: String): MutableList<FileMeta?> {
                resetSuicideTask()
                val ret = ArrayList<FileMeta?>()
                val f = File(resolvePath(path))
                val children = f.listFiles()
                if (children != null) {
                    for (child in children) {
                        ret.add(loadFileMeta(child.getPath()))
                    }
                }
                return ret
            }

            override fun loadFileMeta(path: String): FileMeta {
                resetSuicideTask()
                val f = File(resolvePath(path))
                val displayName =
                    if (f == sharedStorageRoot) {
                        getString(R.string.app_name)
                    } else {
                        f.getName()
                    }
                var mime: String?
                var flags: Int

                if (f.isDirectory()) {
                    mime = DocumentsContract.Document.MIME_TYPE_DIR
                    flags = (
                        DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE
                            or DocumentsContract.Document.FLAG_SUPPORTS_DELETE
                    )
                } else {
                    mime =
                        MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                            Utility.getFileExtension(f.getAbsolutePath()),
                        )
                    flags = DocumentsContract.Document.FLAG_SUPPORTS_DELETE
                    if (mime != null && (mime.startsWith("image/") || mime.startsWith("video/"))) {
                        flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL
                    }
                    if (mime == null) {
                        mime = "application/unknown"
                    }
                }
                return FileMeta(
                    f.getAbsolutePath(),
                    displayName,
                    f.length(),
                    f.lastModified(),
                    mime,
                    flags,
                )
            }

            override fun openFile(
                path: String,
                mode: String?,
            ): ParcelFileDescriptor? {
                resetSuicideTask()
                val f = File(resolvePath(path))
                val numericMode = ParcelFileDescriptor.parseMode(mode)

                try {
                    if ((numericMode and ParcelFileDescriptor.MODE_WRITE_ONLY) != 0) {
                        // When the file is opened in writable mode, and the file is of a media
                        // type, we need to notify the media scanner of the update.
                        // Even though this is done as part of file creation as well, that scan
                        // might have failed because it happened before the writer was able to
                        // finish writing.
                        return ParcelFileDescriptor.open(
                            f,
                            numericMode,
                            mHandler,
                            ParcelFileDescriptor.OnCloseListener { e: IOException? ->
                                val mime =
                                    MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                                        Utility.getFileExtension(f.getAbsolutePath()),
                                    )
                                notifyMediaScannerIfNecessary(f, mime)
                            },
                        )
                    } else {
                        return ParcelFileDescriptor.open(f, numericMode)
                    }
                } catch (e: IOException) {
                    return null
                }
            }

            override fun openThumbnail(
                path: String,
                sizeHint: Point,
            ): ParcelFileDescriptor? {
                resetSuicideTask()
                val fullPath = resolvePath(path)
                val mime =
                    MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                        Utility.getFileExtension(fullPath),
                    )
                if (mime == null) {
                    return null
                }
                if (mime.startsWith("image/")) {
                    // Image thumbnail
                    return loadImageThumbnail(fullPath, sizeHint)
                } else if (mime.startsWith("video/")) {
                    // Video thumbnail
                    return loadVideoThumbnail(fullPath, sizeHint)
                } else {
                    return null
                }
            }

            override fun createFile(
                path: String?,
                mimeType: String?,
                displayName: String?,
            ): String? {
                resetSuicideTask()
                val f: File?
                var fullPath = path + "/" + displayName
                val isDirectory =
                    DocumentsContract.Document.MIME_TYPE_DIR == mimeType
                val shouldAppendExtension =
                    mimeType != null && !isDirectory && (mimeType != "application/octet-stream")

                // Append extension for files if a MIME type is specified
                if (shouldAppendExtension) {
                    val extensionPart =
                        "." + MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
                    if (!fullPath.endsWith(extensionPart)) {
                        fullPath += extensionPart
                    }
                }

                // Now we can create the file / directory
                f = File(resolvePath(fullPath))
                try {
                    if ((isDirectory && !f.mkdir()) || (!isDirectory && !f.createNewFile())) {
                        return null
                    }
                } catch (e: IOException) {
                    return null
                }

                notifyMediaScannerIfNecessary(f, mimeType)

                return f.getAbsolutePath()
            }

            override fun deleteFile(path: String): String {
                resetSuicideTask()
                val f = File(resolvePath(path))
                f.delete()
                return checkNotNull(f.parentFile).absolutePath
            }

            override fun isChildOf(
                parent: String,
                child: String,
            ): Boolean {
                val parentFile = File(resolvePath(parent))
                val childFile = File(resolvePath(child))
                var parentPath = parentFile.getAbsolutePath()
                if (parentPath.get(parentPath.length - 1) != '/') {
                    parentPath += "/" // Make sure it ends with '/'
                }
                return parentFile.exists() && parentFile.isDirectory() &&
                    childFile.exists() &&
                    childFile.getAbsolutePath().startsWith(parentPath)
            }
        }

    override fun onBind(intent: Intent?): IBinder? {
        resetSuicideTask()
        return mStub
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d("FileShuttleService", "being destroyed")
    }

    private fun resolvePath(path: String): String {
        if (path.startsWith(CrossProfileDocumentsProvider.DUMMY_ROOT)) {
            return path.replaceFirst(
                CrossProfileDocumentsProvider.DUMMY_ROOT.toRegex(),
                checkNotNull(sharedStorageRoot).absolutePath,
            )
        } else {
            return path
        }
    }

    private fun resetSuicideTask() {
        mHandler.removeCallbacks(mSuicideTask)
        mHandler.postDelayed(mSuicideTask, TIMEOUT)
    }

    private fun suicide() {
        mHandler.removeCallbacks(mSuicideTask)
        (getApplication() as WorkAlcoveApplication).unbindFileShuttleService()
        stopSelf()
    }

    private fun loadImageThumbnail(
        fullPath: String,
        sizeHint: Point,
    ): ParcelFileDescriptor? {
        var bmp: Bitmap?
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                bmp =
                    ThumbnailUtils.createImageThumbnail(
                        File(fullPath),
                        thumbnailSize(sizeHint),
                        null,
                    )
            } catch (e: IOException) {
                bmp = Utility.decodeSampledBitmap(fullPath, sizeHint.x, sizeHint.y)
            }
        } else {
            bmp = Utility.decodeSampledBitmap(fullPath, sizeHint.x, sizeHint.y)
        }
        return if (bmp == null) null else bitmapToFd(bmp)
    }

    private fun loadVideoThumbnail(
        fullPath: String,
        sizeHint: Point,
    ): ParcelFileDescriptor? {
        var bmp: Bitmap?
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                bmp =
                    ThumbnailUtils.createVideoThumbnail(
                        File(fullPath),
                        thumbnailSize(sizeHint),
                        null,
                    )
            } catch (e: IOException) {
                bmp = null
            }
        } else {
            bmp = createLegacyVideoThumbnail(fullPath)
        }
        return if (bmp == null) null else bitmapToFd(bmp)
    }

    @Suppress("deprecation")
    private fun createLegacyVideoThumbnail(fullPath: String): Bitmap? {
        // The String overload is the available platform API on Android 7 through 9.
        return ThumbnailUtils.createVideoThumbnail(fullPath, MediaStore.Video.Thumbnails.MINI_KIND)
    }

    // Fallback method for thumbnail loading: just load from disk, but load a scaled down version
    private fun loadBitmapThumbnail(
        path: String?,
        sizeHint: Point,
    ): ParcelFileDescriptor? {
        val bmp = Utility.decodeSampledBitmap(path, sizeHint.x, sizeHint.y)

        if (bmp == null) {
            return null
        }

        return bitmapToFd(bmp)
    }

    private fun bitmapToFd(bmp: Bitmap): ParcelFileDescriptor? {
        val pair: Array<ParcelFileDescriptor?>
        try {
            // Use a pipe as a virtual in-memory ParcelFileDescriptor
            pair = ParcelFileDescriptor.createPipe()
        } catch (e: IOException) {
            return null
        }

        // Send the bitmap into the pipe in another thread, so that we can return the
        // reading fd to the Documents UI before we finish sending the Bitmap.
        Thread(
            Runnable {
                try {
                    FileOutputStream(pair[1]!!.getFileDescriptor()).use { os ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, os)
                        os.flush()
                    }
                } catch (e: IOException) {
                    // ...
                }
                bmp.recycle()
            },
        ).start()

        return pair[0]
    }

    private fun notifyMediaScannerIfNecessary(
        f: File,
        mimeType: String?,
    ) {
        // Scan after the file has been created or its output stream has closed.
        if (mimeType != null && (mimeType.startsWith("image/") || mimeType.startsWith("video/"))) {
            MediaScannerConnection.scanFile(
                this,
                arrayOf<String>(f.getAbsolutePath()),
                arrayOf<String>(mimeType),
                null,
            )
        }
    }

    companion object {
        const val TIMEOUT: Long = 10000

        private fun thumbnailSize(sizeHint: Point): Size = Size(max(1, sizeHint.x), max(1, sizeHint.y))

        @get:Suppress("deprecation")
        private val sharedStorageRoot: File?
            get() = // Work Alcove's DocumentsProvider exposes shared storage paths and requires MANAGE_EXTERNAL_STORAGE.
                Environment.getExternalStorageDirectory()
    }
}
