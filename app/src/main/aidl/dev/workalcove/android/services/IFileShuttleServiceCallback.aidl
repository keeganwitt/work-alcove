// IFileShuttleServiceCallback.aidl
package dev.workalcove.android.services;

import dev.workalcove.android.services.IFileShuttleService;

interface IFileShuttleServiceCallback {
    void callback(in IFileShuttleService service);
}
