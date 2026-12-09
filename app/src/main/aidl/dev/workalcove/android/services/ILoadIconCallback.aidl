// ILoadIconCallback.aidl
package dev.workalcove.android.services;

import android.graphics.Bitmap;

interface ILoadIconCallback {
    void callback(in Bitmap icon);
}
