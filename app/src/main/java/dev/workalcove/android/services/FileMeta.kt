package dev.workalcove.android.services

import android.os.Parcel
import android.os.Parcelable
import android.os.Parcelable.Creator

class FileMeta : Parcelable {
    val documentId: String?
    val displayName: String?
    val size: Long
    val lastModified: Long
    val mimeType: String?
    val flags: Int

    constructor(
        documentId: String?,
        displayName: String?,
        size: Long,
        lastModified: Long,
        mimeType: String?,
        flags: Int
    ) {
        this.documentId = documentId
        this.displayName = displayName
        this.size = size
        this.lastModified = lastModified
        this.mimeType = mimeType
        this.flags = flags
    }

    protected constructor(source: Parcel) {
        this.documentId = source.readString()
        this.displayName = source.readString()
        this.size = source.readLong()
        this.lastModified = source.readLong()
        this.mimeType = source.readString()
        this.flags = source.readInt()
    }

    override fun describeContents(): Int {
        return 0
    }

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(documentId)
        dest.writeString(displayName)
        dest.writeLong(size)
        dest.writeLong(lastModified)
        dest.writeString(mimeType)
        dest.writeInt(this.flags)
    }

    companion object {
        @JvmField
        val CREATOR: Creator<FileMeta> = object : Creator<FileMeta> {
            override fun createFromParcel(source: Parcel): FileMeta {
                return FileMeta(source)
            }

            override fun newArray(size: Int): Array<FileMeta?> {
                return arrayOfNulls<FileMeta>(size)
            }
        }
    }
}
