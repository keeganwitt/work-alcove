// IUriOpener.aidl
package com.github.keeganwitt.workalcove.util;

import android.os.ParcelFileDescriptor;

interface IUriOpener {
    ParcelFileDescriptor openFile(in String mode);
}
