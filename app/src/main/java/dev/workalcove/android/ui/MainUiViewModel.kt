package dev.workalcove.android.ui

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel

/** Activity-scoped state shared by the main screen and its profile list fragments.  */
class MainUiViewModel : ViewModel() {
    enum class EventType {
        REFRESH_APPS,
        CONTEXT_MENU_CLOSED
    }

    private val mSearchQuery = MutableLiveData<String?>("")
    private val mEvents = MutableLiveData<UiEvent?>()

    fun searchQuery(): LiveData<String?> {
        return mSearchQuery
    }

    fun events(): LiveData<UiEvent?> {
        return mEvents
    }

    fun setSearchQuery(query: String?) {
        mSearchQuery.setValue(query)
    }

    fun refreshApps(remoteProfile: Boolean) {
        postEvent(EventType.REFRESH_APPS, remoteProfile)
    }

    fun contextMenuClosed(remoteProfile: Boolean) {
        postEvent(EventType.CONTEXT_MENU_CLOSED, remoteProfile)
    }

    private fun postEvent(type: EventType?, remoteProfile: Boolean) {
        mEvents.setValue(UiEvent(type, remoteProfile))
    }

    class UiEvent internal constructor(private val mType: EventType?, val isRemoteProfile: Boolean) {
        private var mHandled = false

        fun type(): EventType? {
            return mType
        }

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
