// IGetAppsCallback.aidl
package dev.workalcove.android.services;

import dev.workalcove.android.util.ApplicationInfoWrapper;

interface IGetAppsCallback {
    void callback(in List<ApplicationInfoWrapper> apps);
}
