// IGetAppsCallback.aidl
package com.github.keeganwitt.workalcove.services;

import com.github.keeganwitt.workalcove.util.ApplicationInfoWrapper;

interface IGetAppsCallback {
    void callback(in List<ApplicationInfoWrapper> apps);
}
