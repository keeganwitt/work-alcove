package com.github.keeganwitt.workalcove.ui

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.core.AppCapabilityFilter
import com.github.keeganwitt.workalcove.services.ILoadIconCallback
import com.github.keeganwitt.workalcove.services.IWorkProfileService
import com.github.keeganwitt.workalcove.util.ApplicationInfoWrapper
import com.google.android.material.card.MaterialCardView
import java.util.Locale

internal class AppListAdapter(
    private val mService: IWorkProfileService,
    private val mDefaultIcon: Drawable?,
) : RecyclerView.Adapter<AppListAdapter.ViewHolder?>() {
    internal inner class ViewHolder(
        view: View,
    ) : RecyclerView.ViewHolder(view) {
        private val mCard: MaterialCardView = view.findViewById(R.id.list_app_card)
        private val mIcon: ImageView = view.findViewById(R.id.list_app_icon)
        private val mTitle: TextView = view.findViewById(R.id.list_app_title)
        private val mPackage: TextView = view.findViewById(R.id.list_app_package)
        private val mBadges: TextView = view.findViewById(R.id.list_app_badges)

        // This text view shows the order of all selected items
        private val mSelectOrder: TextView = view.findViewById(R.id.list_app_select_order)
        var mIndex: Int = -1

        init {
            view.setOnClickListener { v: View? -> onClick() }
            if (mAllowMultiSelect) {
                view.setOnLongClickListener { v: View? -> onLongClick() }
            }
        }

        private fun currentIndex(): Int {
            val pos = getBindingAdapterPosition()
            return if (pos != RecyclerView.NO_POSITION) pos else mIndex
        }

        fun onClick() {
            val pos = currentIndex()
            if (pos == -1) return

            if (!isMultiSelectMode) {
                // Show available operations via the Fragment
                // pass the full info to it, since we can't be sure
                // the index won't change
                if (mContextMenuHandler != null) {
                    mContextMenuHandler!!.showContextMenu(mList[pos], itemView)
                }
            } else {
                // In multi-select mode, single clicks just adds to the selection
                // or cancels the selection if already selected
                if (!mSelectedIndices.contains(pos)) {
                    select()
                } else {
                    deselect()
                }
            }
        }

        fun onLongClick(): Boolean {
            val pos = currentIndex()
            if (pos == -1) return false

            // If we have an action mode handler, we notify it to enter
            // action mode on long click, and register this adapter
            // to be in multi-select mode
            if (!isMultiSelectMode && mActionModeHandler != null && mActionModeHandler!!.createActionMode()) {
                isMultiSelectMode = true
                select()
                return true
            } else {
                return false
            }
        }

        // When the user selects the item
        // we need to play the animation of the "select order" appearing
        // on the right side of the item view
        fun select() {
            val pos = currentIndex()
            if (pos == -1) return
            mSelectedIndices.add(pos)
            mSelectOrder.clearAnimation()
            mSelectOrder.startAnimation(
                AnimationUtils.loadAnimation(
                    itemView.context,
                    R.anim.scale_appear,
                ),
            )
            showSelectOrder(pos)
        }

        // When the user deselects the item
        fun deselect() {
            val pos = currentIndex()
            if (pos == -1) return
            mSelectedIndices.remove(pos as Int?)
            mSelectOrder.clearAnimation()
            setUnselectedBackground(pos)
            val anim = AnimationUtils.loadAnimation(itemView.context, R.anim.scale_hide)
            anim.setAnimationListener(
                object : Animation.AnimationListener {
                    override fun onAnimationStart(animation: Animation?) {
                    }

                    override fun onAnimationEnd(animation: Animation?) {
                        if (mActionModeCancelHandler != null && mSelectedIndices.isEmpty()) {
                            // If there is no selection left, tell parent to cancel the action mode.
                            mActionModeCancelHandler!!.cancelActionMode()
                        }
                        // Update the deselected item and remaining selected items whose order badge shifted.
                        if (pos < mList.size) {
                            notifyItemChanged(pos)
                        }
                        for (selectedIdx in ArrayList<Int?>(mSelectedIndices)) {
                            if (selectedIdx!! >= 0 && selectedIdx < mList.size) {
                                notifyItemChanged(selectedIdx)
                            }
                        }
                    }

                    override fun onAnimationRepeat(animation: Animation?) {
                    }
                },
            )
            mSelectOrder.startAnimation(anim)
        }

        // When an item should be displayed in selected state
        // (not necessarily when the user clicked on it; the view might have been recycled)
        fun showSelectOrder(pos: Int) {
            if (!mList[pos].isHidden) {
                setCardColor(R.color.selectedAppBackground)
            } else {
                setCardColor(R.color.selectedAndDisabledAppBackground)
            }
            mSelectOrder.visibility = View.VISIBLE
            mSelectOrder.text = String.format(Locale.getDefault(), "%d", mSelectedIndices.indexOf(pos) + 1)
        }

        // When an item should be displayed in deselected state
        fun hideSelectOrder(pos: Int) {
            setUnselectedBackground(pos)
            mSelectOrder.visibility = View.GONE
        }

        // Set the background when not in the selected state
        fun setUnselectedBackground(pos: Int) {
            if (!mList[pos].isHidden) {
                setCardColor(R.color.md_theme_surface)
            } else {
                setCardColor(R.color.disabledAppBackground)
            }
        }

        fun setCardColor(colorRes: Int) {
            mCard.setCardBackgroundColor(ContextCompat.getColor(itemView.context, colorRes))
        }

        fun setIndex(index: Int) {
            mIndex = index

            if (mIndex >= 0) {
                // Clear all animations first
                mSelectOrder.clearAnimation()

                val info = mList[mIndex]
                val ctx = itemView.context
                mPackage.text = info.packageName
                if (info.packageName in mOtherProfilePackages) {
                    mBadges.visibility = View.VISIBLE
                    mBadges.text = ctx.getString(R.string.app_badge_cloned)
                } else {
                    mBadges.visibility = View.GONE
                    mBadges.text = null
                }

                if (info.isHidden) {
                    val label = String.format(mLabelDisabled!!, info.label)
                    mTitle.text = label
                } else if (info.isSuspended) {
                    mTitle.text = ctx.getString(R.string.list_item_suspended, info.label)
                } else {
                    mTitle.setText(info.label)
                }

                // Special logic when in multi-select mode and this item is selected
                if (isMultiSelectMode && mSelectedIndices.contains(mIndex)) {
                    showSelectOrder(mIndex)
                } else {
                    hideSelectOrder(mIndex)
                }

                // Load the application icon from cache
                // or populate the cache through the service
                if (mIconCache.containsKey(info.packageName)) {
                    mIcon.setImageBitmap(mIconCache[info.packageName])
                } else {
                    mIcon.setImageDrawable(mDefaultIcon)

                    try {
                        mService.loadIcon(
                            info,
                            object : ILoadIconCallback.Stub() {
                                override fun callback(icon: Bitmap?) {
                                    if (currentIndex() == index) {
                                        mHandler.post { mIcon.setImageBitmap(icon) }
                                    }

                                    synchronized(AppListAdapter::class.java) {
                                        mIconCache.put(info.packageName, icon)
                                    }
                                }
                            },
                        )
                    } catch (e: RemoteException) {
                        // Do Nothing
                    }
                }
            }
        }
    }

    fun interface ContextMenuHandler {
        fun showContextMenu(
            info: ApplicationInfoWrapper?,
            view: View?,
        )
    }

    fun interface ActionModeHandler {
        fun createActionMode(): Boolean
    }

    fun interface ActionModeCancelHandler {
        fun cancelActionMode()
    }

    // The ORIGINAL list of applications without filtering
    private val mOrigList: MutableList<ApplicationInfoWrapper> = ArrayList()

    // The list of applications that is ACTUALLY displayed
    // (after filtering by search query if applicable)
    private var mList: MutableList<ApplicationInfoWrapper> = ArrayList()
    private var mSearchQuery: String? = null
    private var mCapabilityFilter: AppCapabilityFilter = AppCapabilityFilter.ALL
    private var mOtherProfilePackages: Set<String> = emptySet()
    private var mLabelDisabled: String? = null
    private val mIconCache: MutableMap<String?, Bitmap?> = HashMap()
    private var mContextMenuHandler: ContextMenuHandler? = null
    private var mActionModeHandler: ActionModeHandler? = null
    private var mActionModeCancelHandler: ActionModeCancelHandler? = null
    private val mHandler = Handler(Looper.getMainLooper())

    // Multi-selection mode
    private var mAllowMultiSelect = false
    var isMultiSelectMode: Boolean = false
        private set
    private val mSelectedIndices: MutableList<Int> = ArrayList()

    fun setContextMenuHandler(handler: ContextMenuHandler?) {
        mContextMenuHandler = handler
    }

    // When we enter multi-select mode, we have to notify our parent fragment
    // to enter action mode, in order to show the specific menus
    fun setActionModeHandler(handler: ActionModeHandler?) {
        mActionModeHandler = handler
    }

    // When there is no selection left, we have to notify our parent fragment
    // to exit action mode
    fun setActionModeCancelHandler(handler: ActionModeCancelHandler?) {
        mActionModeCancelHandler = handler
    }

    fun allowMultiSelect() {
        mAllowMultiSelect = true
    }

    fun cancelMultiSelectMode() {
        isMultiSelectMode = false
        val previousSelection: MutableList<Int?> = ArrayList(mSelectedIndices)
        mSelectedIndices.clear()
        for (selectedIdx in previousSelection) {
            if (selectedIdx!! >= 0 && selectedIdx < mList.size) {
                notifyItemChanged(selectedIdx)
            }
        }
    }

    val selectedItems: List<ApplicationInfoWrapper>?
        get() {
            if (!isMultiSelectMode) return null
            if (mSelectedIndices.isEmpty()) return null

            return mSelectedIndices.map { mList[it] }
        }

    fun setData(apps: List<ApplicationInfoWrapper>) {
        mOrigList.clear()
        mIconCache.clear()
        mOrigList.addAll(apps)
        notifyChange()
    }

    // null = clear search query
    fun setSearchQuery(query: String?) {
        mSearchQuery = query?.lowercase()?.trim { it <= ' ' }
        notifyChange()
    }

    fun setCapabilityFilter(filter: AppCapabilityFilter) {
        if (mCapabilityFilter != filter) {
            mCapabilityFilter = filter
            notifyChange()
        }
    }

    fun setOtherProfilePackages(packages: Set<String>) {
        if (mOtherProfilePackages != packages) {
            mOtherProfilePackages = packages
            if (mCapabilityFilter == AppCapabilityFilter.CLONED ||
                mCapabilityFilter == AppCapabilityFilter.NOT_CLONED
            ) {
                notifyChange()
            } else {
                notifyItemRangeChanged(0, mList.size)
            }
        }
    }

    // Call this on ACTUAL data set change and/or search query change
    private fun notifyChange() {
        val oldList: MutableList<ApplicationInfoWrapper> = ArrayList(mList)
        val newList: MutableList<ApplicationInfoWrapper> =
            mOrigList
                .filter { app ->
                    mCapabilityFilter.matches(app, mOtherProfilePackages) &&
                        (
                            mSearchQuery == null ||
                                app.packageName.lowercase().contains(mSearchQuery!!) ||
                                app.label
                                    .orEmpty()
                                    .lowercase()
                                    .contains(mSearchQuery!!)
                        )
                }.toMutableList()
        val diffResult =
            DiffUtil.calculateDiff(
                object : DiffUtil.Callback() {
                    override fun getOldListSize(): Int = oldList.size

                    override fun getNewListSize(): Int = newList.size

                    override fun areItemsTheSame(
                        oldItemPosition: Int,
                        newItemPosition: Int,
                    ): Boolean =
                        oldList[oldItemPosition].packageName ==
                            newList[newItemPosition]
                                .packageName

                    override fun areContentsTheSame(
                        oldItemPosition: Int,
                        newItemPosition: Int,
                    ): Boolean {
                        val oldItem = oldList[oldItemPosition]
                        val newItem = newList[newItemPosition]
                        return oldItem.label == newItem.label &&
                            oldItem.isHidden == newItem.isHidden &&
                            oldItem.isSuspended == newItem.isSuspended &&
                            oldItem.isCritical == newItem.isCritical &&
                            oldItem.hasQueryAllPackages == newItem.hasQueryAllPackages &&
                            oldItem.hasManageExternalStorage == newItem.hasManageExternalStorage &&
                            oldItem.enabled == newItem.enabled
                    }
                },
            )
        mList = newList
        diffResult.dispatchUpdatesTo(this)
    }

    override fun getItemCount(): Int = mList.size

    fun getItem(position: Int): ApplicationInfoWrapper? = mList.getOrNull(position)

    override fun onCreateViewHolder(
        viewGroup: ViewGroup,
        i: Int,
    ): ViewHolder {
        if (mLabelDisabled == null) {
            mLabelDisabled = viewGroup.context.getString(R.string.list_item_disabled)
        }
        val inflater = LayoutInflater.from(viewGroup.context)
        val view = inflater.inflate(R.layout.app_list_item, viewGroup, false)
        val vh = ViewHolder(view)
        vh.setIndex(i)
        return vh
    }

    override fun onBindViewHolder(
        viewHolder: ViewHolder,
        i: Int,
    ) {
        viewHolder.setIndex(i)
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.setIndex(-1)
    }
}
