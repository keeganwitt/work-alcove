package com.github.keeganwitt.workalcove.util

import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.github.keeganwitt.workalcove.BuildConfig
import java.io.FileNotFoundException

// A simple and naïve FileProvider which forwards content Uris
// to a given Uri from another profile through UriForwardProxy
// This class can, for now, only forward one Uri each time.
// It forwards all requests to one Uri assigned through
// static methods.
class FileProviderProxy : FileProvider() {
    @Throws(FileNotFoundException::class)
    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor? =
        if (uri.path!!.startsWith(FORWARD_PATH_PREFIX) && sProxy != null) {
            // If we are now in the FORWARD_PATH_PREFIX
            // We just forward the request to the UriForwardProxy
            sProxy!!.open(mode)
        } else {
            super.openFile(uri, mode)
        }

    companion object {
        private const val AUTHORITY_NAME = BuildConfig.APPLICATION_ID + ".files"
        private const val FORWARD_PATH_PREFIX =
            "/forward/" // All content Uris pointing to this path indicates forwarded Fd.
        private var sProxy: UriForwardProxy? = null

        // Register the Uri to be forwarded
        // Returns an automatically generated temporary Uri for this request
        fun setUriForwardProxy(
            proxy: UriForwardProxy?,
            suffix: String?,
        ): Uri {
            sProxy = proxy
            return ("content://" + AUTHORITY_NAME + FORWARD_PATH_PREFIX + "temp." + suffix).toUri()
        }

        // Close and delete the current forwarder
        fun clearForwardProxy() {
            sProxy = null
        }
    }
}
