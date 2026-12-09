// IWorkProfileService.aidl
package dev.workalcove.android.services;

import android.content.pm.ApplicationInfo;
import android.os.Bundle;

import dev.workalcove.android.services.IAppInstallCallback;
import dev.workalcove.android.services.IGetAppsCallback;
import dev.workalcove.android.services.ILoadIconCallback;
import dev.workalcove.android.services.IStartActivityProxy;
import dev.workalcove.android.util.ApplicationInfoWrapper;
import dev.workalcove.android.util.UriForwardProxy;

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
