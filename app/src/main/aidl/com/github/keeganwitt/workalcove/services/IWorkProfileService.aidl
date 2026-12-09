// IWorkProfileService.aidl
package com.github.keeganwitt.workalcove.services;

import android.content.pm.ApplicationInfo;
import android.os.Bundle;

import com.github.keeganwitt.workalcove.services.IAppInstallCallback;
import com.github.keeganwitt.workalcove.services.IGetAppsCallback;
import com.github.keeganwitt.workalcove.services.ILoadIconCallback;
import com.github.keeganwitt.workalcove.services.IStartActivityProxy;
import com.github.keeganwitt.workalcove.util.ApplicationInfoWrapper;
import com.github.keeganwitt.workalcove.util.UriForwardProxy;

interface IWorkProfileService {
    void ping();
    void stopWorkProfileService(boolean kill);
    void getApps(IGetAppsCallback callback, boolean showAll);
    void loadIcon(in ApplicationInfoWrapper info, ILoadIconCallback callback);
    void installApp(in ApplicationInfoWrapper app, IAppInstallCallback callback);
    void installApk(in UriForwardProxy uri, IAppInstallCallback callback);
    void uninstallApp(in ApplicationInfoWrapper app, IAppInstallCallback callback);
    void freezeApp(in ApplicationInfoWrapper app);
    void unfreezeApp(in ApplicationInfoWrapper app);
    boolean hasUsageStatsPermission();
    boolean hasSystemAlertPermission();
    boolean hasAllFileAccessPermission();
    List<String> getCrossProfileWidgetProviders();
    boolean setCrossProfileWidgetProviderEnabled(String pkgName, boolean enabled);
    void setStartActivityProxy(in IStartActivityProxy proxy);
    List<String> getCrossProfilePackages();
    void setCrossProfilePackages(in List<String> packages);
    Bundle getManagedApplicationRestrictions(String packageName);
    void setManagedApplicationRestrictions(String packageName, in Bundle restrictions);
}
