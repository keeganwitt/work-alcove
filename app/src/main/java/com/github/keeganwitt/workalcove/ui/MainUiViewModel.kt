package com.github.keeganwitt.workalcove.ui

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.github.keeganwitt.workalcove.core.AppCapabilityFilter

/** Activity-scoped state shared by the main screen and its profile list fragments.  */
class MainUiViewModel : ViewModel() {
    enum class EventType {
        REFRESH_APPS,
        CONTEXT_MENU_CLOSED,
    }

    private val mSearchQuery = MutableLiveData<String?>("")
    private val mAppFilter = MutableLiveData(AppCapabilityFilter.ALL)
    private val mMainPackages = MutableLiveData<Set<String>>(emptySet())
    private val mWorkPackages = MutableLiveData<Set<String>>(emptySet())
    private val mEvents = MutableLiveData<UiEvent?>()

    fun searchQuery(): LiveData<String?> = mSearchQuery

    fun appFilter(): LiveData<AppCapabilityFilter> = mAppFilter

    fun otherProfilePackages(isRemote: Boolean): LiveData<Set<String>> = if (isRemote) mMainPackages else mWorkPackages

    fun events(): LiveData<UiEvent?> = mEvents

    fun setProfilePackages(
        isRemote: Boolean,
        packages: Set<String>,
    ) {
        if (isRemote) {
            mWorkPackages.setValue(packages)
        } else {
            mMainPackages.setValue(packages)
        }
    }

    fun setSearchQuery(query: String?) {
        mSearchQuery.setValue(query)
    }

    fun setAppFilter(filter: AppCapabilityFilter) {
        mAppFilter.setValue(filter)
    }

    fun refreshApps(remoteProfile: Boolean) {
        postEvent(EventType.REFRESH_APPS, remoteProfile)
    }

    fun contextMenuClosed(remoteProfile: Boolean) {
        postEvent(EventType.CONTEXT_MENU_CLOSED, remoteProfile)
    }

    private fun postEvent(
        type: EventType?,
        remoteProfile: Boolean,
    ) {
        mEvents.setValue(UiEvent(type, remoteProfile))
    }

    class UiEvent internal constructor(
        private val mType: EventType?,
        val isRemoteProfile: Boolean,
    ) {
        private var mHandled = false

        fun type(): EventType? = mType

        @Synchronized
        fun markHandled(): Boolean {
            if (mHandled) {
                return false
            }
            mHandled = true
            return true
        }
    }
}
