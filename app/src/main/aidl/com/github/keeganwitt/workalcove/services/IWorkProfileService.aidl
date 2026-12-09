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
    void suspendApp(in ApplicationInfoWrapper app);
    void unsuspendApp(in ApplicationInfoWrapper app);
    void batchFreezeApps(in List<String> packageNames);
    void batchUnfreezeApps(in List<String> packageNames);
    void batchSuspendApps(in List<String> packageNames, boolean suspend);
    void renameWorkProfile(String name);
    void repairWorkProfile();
    void destroyWorkProfile();
    boolean hasUsageStatsPermission();
    boolean hasSystemAlertPermission();
    boolean hasAllFileAccessPermission();
    boolean hasInstallPackagesPermission();
    List<String> getCrossProfileWidgetProviders();
    boolean setCrossProfileWidgetProviderEnabled(String pkgName, boolean enabled);
    void setStartActivityProxy(in IStartActivityProxy proxy);
    List<String> getCrossProfilePackages();
    void setCrossProfilePackages(in List<String> packages);
    Bundle getManagedApplicationRestrictions(String packageName);
    void setManagedApplicationRestrictions(String packageName, in Bundle restrictions);
    Bundle getPermissionSupervisionApps(String permission);
    boolean setAppPermissionDenied(String packageName, String permission, boolean denied);
    int batchRevokePermissionForUserApps(String permission);
    Bundle getImageCaptureProviders();
    void setImageCaptureProvider(String flattenedComponent);
    boolean sendFileToWorkDownloads(in UriForwardProxy uri, String displayName, String mimeType);
    boolean setAdbSecure(boolean enabled);
    boolean setUsbFileTransferBlocked(boolean blocked);
    boolean isUsbFileTransferRestrictionSupported();
    void openAppDetails(String packageName);
}
