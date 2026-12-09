package com.github.keeganwitt.workalcove.util

import android.content.Context
import android.net.Uri
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import android.os.Parcelable.Creator
import android.os.RemoteException
import java.io.FileNotFoundException

// A wrapper over Uri to remotely open an Uri through AIDL
// This is used to forward Content URIs through the profile
// boundary.
class UriForwardProxy : Parcelable {
    private val mOpener: IUriOpener

    private constructor(opener: IUriOpener) {
        mOpener = opener
    }

    constructor(context: Context, uri: Uri) {
        val resolver = context.getContentResolver()
        mOpener =
            object : IUriOpener.Stub() {
                override fun openFile(mode: String): ParcelFileDescriptor? {
                    try {
                        return resolver.openFileDescriptor(uri, mode)
                    } catch (e: FileNotFoundException) {
                        return null
                    }
                }
            }
    }

    fun open(mode: String?): ParcelFileDescriptor? {
        try {
            return mOpener.openFile(mode)
        } catch (e: RemoteException) {
            return null
        }
    }

    override fun writeToParcel(
        dest: Parcel,
        flags: Int,
    ) {
        dest.writeBinderArray(arrayOf<IBinder?>(mOpener.asBinder()))
    }

    override fun describeContents(): Int = 0

    companion object {
        @JvmField
        val CREATOR: Creator<UriForwardProxy> =
            object : Creator<UriForwardProxy> {
                override fun newArray(size: Int): Array<UriForwardProxy?> = arrayOfNulls<UriForwardProxy>(0)

                override fun createFromParcel(source: Parcel): UriForwardProxy {
                    val arr = arrayOfNulls<IBinder>(1)
                    source.readBinderArray(arr)
                    val opener = IUriOpener.Stub.asInterface(arr[0])
                    return UriForwardProxy(opener)
                }
            }
    }
}
