// IFileShuttleServiceCallback.aidl
package com.github.keeganwitt.workalcove.services;

import com.github.keeganwitt.workalcove.services.IFileShuttleService;

interface IFileShuttleServiceCallback {
    void callback(in IFileShuttleService service);
}
