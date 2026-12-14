package com.github.keeganwitt.workalcove.util

import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import com.github.keeganwitt.workalcove.BuildConfig
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.services.FileMeta
import com.github.keeganwitt.workalcove.services.FileShuttleService
import com.github.keeganwitt.workalcove.services.IFileShuttleService
import com.github.keeganwitt.workalcove.services.IFileShuttleServiceCallback
import com.github.keeganwitt.workalcove.ui.DummyActivity

// A document provider to show files across the profile boundary
// in the system's Documents UI.
// This is an interface to FileShuttleService
class CrossProfileDocumentsProvider : DocumentsProvider() {
    private var mService: IFileShuttleService? = null
    private val mHandler = Handler(Looper.getMainLooper())

    // Periodic task to release the handle to the service
    // Since DocumentsProvider may persist for a long time,
    // We just release the service when idle, thus enabling the
    // system to release memory
    private val mReleaseServiceTask = Runnable { this.releaseService() }
    private val mLock = Any()

    private fun doBindService() {
        // Call DummyActivity on the other side to bind the service for us
        val intent: Intent = Intent(DummyActivity.START_FILE_SHUTTLE)
        val extra = Bundle()
        extra.putBinder(
            "callback",
            object : IFileShuttleServiceCallback.Stub() {
                override fun callback(service: IFileShuttleService?) {
                    mService = service
                    synchronized(mLock) {
                        (mLock as Object).notifyAll()
                    }
                }
            },
        )
        intent.putExtra("extra", extra)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            Utility.transferIntentToProfile(checkNotNull(context), intent)
        } catch (e: IllegalStateException) {
            // Try with the other action.
            // We use distinct intent for parent -> profile and profile -> parent,
            // to avoid the action chooser dialog
            // so as a dirty hack here, we just try the other if one is not found.
            intent.setAction(DummyActivity.START_FILE_SHUTTLE_2)
            Utility.transferIntentToProfile(checkNotNull(context), intent)
        }
        checkNotNull(context).startActivity(intent)

        // A hack to convert the asynchronous process of starting service to synchronous
        synchronized(mLock) {
            try {
                (mLock as Object).wait()
            } catch (e: InterruptedException) {
                // ???
            }
        }
    }

    private fun ensureServiceBound() {
        if (mService == null) {
            doBindService()
        } else {
            try {
                mService!!.ping()
                resetReleaseService()
            } catch (e: RemoteException) {
                doBindService()
            }
        }
    }

    private fun releaseService() {
        mService = null
    }

    private fun resetReleaseService() {
        mHandler.removeCallbacks(mReleaseServiceTask)
        mHandler.postDelayed(mReleaseServiceTask, FileShuttleService.TIMEOUT / 2)
    }

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<String?>?): Cursor {
        val result = MatrixCursor(if (projection == null) DEFAULT_ROOT_PROJECTION else projection)
        val row = result.newRow()
        row.add(DocumentsContract.Root.COLUMN_ROOT_ID, DUMMY_ROOT)
        row.add(DocumentsContract.Root.COLUMN_DOCUMENT_ID, DUMMY_ROOT)
        row.add(DocumentsContract.Root.COLUMN_ICON, R.mipmap.ic_work_alcove)
        row.add(
            DocumentsContract.Root.COLUMN_TITLE,
            if (Utility.isProfileOwner(checkNotNull(context))) {
                checkNotNull(context).getString(R.string.fragment_profile_main)
            } else {
                val customName = runCatching { SettingsManager.instance.workProfileName }.getOrNull()?.trim().orEmpty()
                customName.ifEmpty { checkNotNull(context).getString(R.string.fragment_profile_work) }
            },
        )
        row.add(
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.FLAG_SUPPORTS_CREATE or DocumentsContract.Root.FLAG_LOCAL_ONLY or
                DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD,
        ) // SUPPORTS_IS_CHILD is required for OPEN_DOCUMENT_TREE
        return result
    }

    override fun queryDocument(
        documentId: String?,
        projection: Array<String?>?,
    ): Cursor? {
        ensureServiceBound()
        val result =
            MatrixCursor(if (projection == null) DEFAULT_DOCUMENT_PROJECTION else projection)
        val fileInfo: FileMeta
        try {
            fileInfo = mService!!.loadFileMeta(documentId)
        } catch (e: RemoteException) {
            return null
        }
        includeFile(result, fileInfo)
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String?,
        projection: Array<String?>?,
        sortOrder: String?,
    ): Cursor? {
        ensureServiceBound()
        val files: MutableList<FileMeta>
        try {
            files = mService!!.loadFiles(parentDocumentId)
        } catch (e: RemoteException) {
            return null
        }
        val result =
            MatrixCursor(if (projection == null) DEFAULT_DOCUMENT_PROJECTION else projection)
        // Allow receiving notification on create / delete
        result.setNotificationUri(
            checkNotNull(context).getContentResolver(),
            DocumentsContract.buildDocumentUri(AUTHORITY, parentDocumentId),
        )

        for (file in files) {
            includeFile(result, file)
        }
        return result
    }

    override fun openDocument(
        documentId: String?,
        mode: String?,
        signal: CancellationSignal?,
    ): ParcelFileDescriptor? {
        ensureServiceBound()
        try {
            return mService!!.openFile(documentId, mode)
        } catch (e: RemoteException) {
            return null
        }
    }

    override fun openDocumentThumbnail(
        documentId: String?,
        sizeHint: Point?,
        signal: CancellationSignal?,
    ): AssetFileDescriptor? {
        ensureServiceBound()
        try {
            return AssetFileDescriptor(
                mService!!.openThumbnail(documentId, sizeHint),
                0,
                AssetFileDescriptor.UNKNOWN_LENGTH,
            )
        } catch (e: RemoteException) {
            return null
        }
    }

    override fun createDocument(
        parentDocumentId: String?,
        mimeType: String?,
        displayName: String?,
    ): String? {
        ensureServiceBound()
        try {
            val ret = mService!!.createFile(parentDocumentId, mimeType, displayName)
            checkNotNull(context).getContentResolver().notifyChange(
                DocumentsContract.buildDocumentUri(AUTHORITY, parentDocumentId),
                null,
            )
            return ret
        } catch (e: RemoteException) {
            return null
        }
    }

    override fun deleteDocument(documentId: String?) {
        ensureServiceBound()
        try {
            val parent = mService!!.deleteFile(documentId)
            checkNotNull(context).getContentResolver().notifyChange(
                DocumentsContract.buildDocumentUri(AUTHORITY, parent),
                null,
            )
        } catch (e: RemoteException) {
        }
    }

    override fun isChildDocument(
        parentDocumentId: String?,
        documentId: String?,
    ): Boolean {
        ensureServiceBound()
        try {
            return mService!!.isChildOf(parentDocumentId, documentId)
        } catch (e: RemoteException) {
            return false
        }
    }

    private fun includeFile(
        cursor: MatrixCursor,
        fileInfo: FileMeta,
    ) {
        val row = cursor.newRow()
        row.add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, fileInfo.documentId)
        row.add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, fileInfo.displayName)
        row.add(DocumentsContract.Document.COLUMN_FLAGS, fileInfo.flags)
        row.add(DocumentsContract.Document.COLUMN_MIME_TYPE, fileInfo.mimeType)
        row.add(DocumentsContract.Document.COLUMN_SIZE, fileInfo.size)
        row.add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, fileInfo.lastModified)
    }

    companion object {
        // The dummy root path that will be replaced by the real path to external storage on the other side
        const val DUMMY_ROOT: String = "/WorkAlcove_storage_root/"
        private val AUTHORITY = BuildConfig.APPLICATION_ID + ".documents"
        private val DEFAULT_ROOT_PROJECTION =
            arrayOf<String>(
                DocumentsContract.Root.COLUMN_ROOT_ID,
                DocumentsContract.Root.COLUMN_DOCUMENT_ID,
                DocumentsContract.Root.COLUMN_ICON,
                DocumentsContract.Root.COLUMN_TITLE,
                DocumentsContract.Root.COLUMN_FLAGS,
            )
        private val DEFAULT_DOCUMENT_PROJECTION =
            arrayOf<String>(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_FLAGS,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )
    }
}
