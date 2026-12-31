/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.utils.ui

import android.content.Context
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import app.nimarkogram.messenger.AppConfig
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.glass.GlassTabView

object MainTabsManager {

    enum class TabType {
        CHATS,
        SETTINGS,
        PROFILE,
        SEARCH,
        FEED,
        NEWS
    }

    data class Tab(
        var type: TabType,

        @JvmField
        var enabled: Boolean
    )

    private data class TabsSnapshot(
        val order: String?,
        val tabs: List<Tab>
    )

    @Volatile
    private var tabsSnapshot: TabsSnapshot? = null

    private fun getSnapshot(): TabsSnapshot {
        val order = AppConfig.mainTabsOrder
        tabsSnapshot?.let { if (it.order == order) return it }
        return synchronized(this) {
            tabsSnapshot?.let { if (it.order == order) return@synchronized it }
            val tabs = loadTabs(order)
            TabsSnapshot(order, tabs).also { tabsSnapshot = it }
        }
    }

    @JvmOverloads
    fun getEnabledTabs(includeSearch: Boolean = false): List<Tab> =
        getEnabledTabsForAccount(org.telegram.messenger.UserConfig.selectedAccount, includeSearch)

    @JvmOverloads
    fun getEnabledTabsForAccount(account: Int, includeSearch: Boolean = false): List<Tab> {
        val sourceVisible = isSourceTabEnabled(account) && hasNewsSource(account)
        return getSnapshot().tabs.filter { tab ->
            when (tab.type) {
                TabType.NEWS -> sourceVisible
                TabType.SEARCH -> includeSearch && tab.enabled
                else -> tab.enabled
            }
        }.map { it.copy(enabled = true) }
    }

    @JvmOverloads
    fun getAllTabs(account: Int = org.telegram.messenger.UserConfig.selectedAccount): List<Tab> =
        getSnapshot().tabs.map { tab ->
            if (tab.type == TabType.NEWS) tab.copy(enabled = isSourceTabEnabled(account)) else tab.copy()
        }

    private fun loadTabs(value: String?): List<Tab> {
        val allPossibleTypes = TabType.entries.filterNot { it == TabType.FEED }.toMutableList()

        val result = mutableListOf<Tab>()

        if (value == null) {
            result.add(Tab(TabType.PROFILE, true))
            result.add(Tab(TabType.CHATS, true))
            result.add(Tab(TabType.NEWS, true))
            result.add(Tab(TabType.SETTINGS, true))
        } else {
            val parts = value.split(",")

            val keepFeedPosition = parts.contains(TabType.FEED.name)
            for (p in parts) {
                val enabled = !p.startsWith("!")
                val typeName = if (enabled) p else p.substring(1)

                try {
                    val savedType = TabType.valueOf(typeName)
                    if (savedType == TabType.NEWS && keepFeedPosition) continue
                    if (savedType == TabType.FEED && (!keepFeedPosition || !enabled)) continue
                    val type = if (savedType == TabType.FEED) TabType.NEWS else savedType
                    if (allPossibleTypes.remove(type)) {
                        result.add(Tab(type, if (type == TabType.CHATS) true else enabled))
                    }
                } catch (_: Exception) {
                }
            }

            for (newType in allPossibleTypes) {
                if (newType == TabType.NEWS) {
                    result.add(result.indexOfFirst { it.type == TabType.CHATS } + 1, Tab(newType, true))
                } else {
                    result.add(Tab(newType, true))
                }
            }
            pinSearchLast(result)
        }

        return result
    }

    private fun preference(account: Int, key: String, fallback: Boolean): Boolean {
        val owner = org.telegram.messenger.UserConfig.getInstance(account).clientUserId
        if (owner == 0L) return fallback
        return AppConfig.getPreferences().getBoolean("${key}_${account}_$owner", fallback)
    }

    private fun setPreference(account: Int, key: String, value: Boolean) {
        val owner = org.telegram.messenger.UserConfig.getInstance(account).clientUserId
        if (owner == 0L) return
        AppConfig.getEditor().putBoolean("${key}_${account}_$owner", value).apply()
    }

    @JvmOverloads
    fun isFeedEnabled(account: Int = org.telegram.messenger.UserConfig.selectedAccount): Boolean =
        preference(account, "nmPersonalFeedEnabled", AppConfig.channelFeedEnabled)

    fun isSourceTabEnabled(account: Int): Boolean =
        preference(account, "nmSourceTabVisible", getSnapshot().tabs.first { it.type == TabType.NEWS }.enabled)

    fun setSourceTabEnabled(account: Int, visible: Boolean) = setPreference(account, "nmSourceTabVisible", visible)

    fun sourceTabTitle(account: Int): Int = if (isNewsModeSelected(account)) R.string.NM_BT_News else R.string.NM_BT_Feed

    fun hasNewsSource(account: Int): Boolean =
        org.telegram.messenger.UserConfig.getInstance(account).isClientActivated && (isFeedEnabled(account) || isNewsAvailable(account))

    fun isNewsModeSelected(account: Int): Boolean {
        if (!isNewsAvailable(account)) return false
        if (!isFeedEnabled(account)) return true
        val owner = org.telegram.messenger.UserConfig.getInstance(account).clientUserId
        if (owner == 0L) return false
        return org.telegram.messenger.MessagesController.getMainSettings(account)
            .getBoolean("nmNewsMode_$owner", false)
    }

    fun setNewsModeSelected(account: Int, news: Boolean) {
        if (!isNewsAvailable(account)) return
        val owner = org.telegram.messenger.UserConfig.getInstance(account).clientUserId
        if (owner != 0L) org.telegram.messenger.MessagesController.getMainSettings(account)
            .edit().putBoolean("nmNewsMode_$owner", news).apply()
    }

    fun setFeedEnabled(enabled: Boolean) = setFeedEnabled(org.telegram.messenger.UserConfig.selectedAccount, enabled)

    fun setFeedEnabled(account: Int, enabled: Boolean) = setPreference(account, "nmPersonalFeedEnabled", enabled)

    fun resetOrder(account: Int) {
        val owner = org.telegram.messenger.UserConfig.getInstance(account).clientUserId
        if (owner != 0L) AppConfig.getEditor()
            .remove("nmSourceTabVisible_${account}_$owner").apply()
        AppConfig.setMainTabsOrder(null)
        tabsSnapshot = null
    }

    fun isNewsAvailable(account: Int): Boolean =
        org.telegram.messenger.UserConfig.getInstance(account).isClientActivated &&
            org.telegram.messenger.MessagesController.getInstance(account).newsFeedAllowed()

    fun createTabView(
        context: Context,
        resourceProvider: Theme.ResourcesProvider?,
        currentAccount: Int,
        type: TabType,
        fromSettings: Boolean,
        showSearch: Boolean
    ): GlassTabView {
        return when (type) {
            TabType.CHATS -> GlassTabView.createMainTab(
                context,
                resourceProvider,
                GlassTabView.TabAnimation.CHATS,
                R.string.MainTabsChats
            )

            TabType.SETTINGS -> {
                if (!hasTab(TabType.PROFILE) && !fromSettings) {
                    GlassTabView.createAvatar(
                        context,
                        resourceProvider,
                        currentAccount,
                        R.string.Settings
                    )
                } else {
                    GlassTabView.createMainTab(
                        context,
                        resourceProvider,
                        GlassTabView.TabAnimation.SETTINGS,
                        R.string.Settings
                    )
                }
            }

            TabType.PROFILE -> GlassTabView.createAvatar(
                context,
                resourceProvider,
                currentAccount,
                R.string.MainTabsProfile
            )

            TabType.NEWS, TabType.FEED -> GlassTabView.createMainTab(
                context, resourceProvider, GlassTabView.TabAnimation.NEWS,
                if (isNewsModeSelected(currentAccount)) R.string.NM_BT_News else R.string.NM_BT_Feed
            )

            TabType.SEARCH -> {
                if (showSearch) {
                    GlassTabView.createStaticTab(
                        context,
                        resourceProvider,
                        R.drawable.outline_header_search,
                        R.string.Search,
                        false
                    )
                } else {
                    GlassTabView(context).apply {
                        visibility = View.GONE
                        layoutParams = RecyclerView.LayoutParams(0, 0)
                    }
                }
            }
        }
    }

    fun getPosition(type: TabType): Int {
        val account = org.telegram.messenger.UserConfig.selectedAccount
        var position = 0
        for (tab in getSnapshot().tabs) {
            if (tab.type == TabType.SEARCH) continue
            if (tab.type == TabType.NEWS) {
                if (!isSourceTabEnabled(account) || !hasNewsSource(account)) continue
            } else if (!tab.enabled) continue
            if (tab.type == type) return position
            position++
        }
        return -1
    }

    fun hasTab(type: TabType): Boolean {
        if (type == TabType.NEWS) {
            val account = org.telegram.messenger.UserConfig.selectedAccount
            return isSourceTabEnabled(account) && hasNewsSource(account)
        }
        return type != TabType.SEARCH && getSnapshot().tabs.any { it.type == type && it.enabled }
    }

    private fun pinSearchLast(tabs: MutableList<Tab>) {
        val search = tabs.indexOfFirst { it.type == TabType.SEARCH }
        if (search >= 0 && search != tabs.lastIndex) tabs.add(tabs.removeAt(search))
    }

    fun saveTabs(tabs: List<Tab>) = saveTabsForAccount(org.telegram.messenger.UserConfig.selectedAccount, tabs)

    fun saveTabsForAccount(account: Int, tabs: List<Tab>) {
        val inheritedNews = getSnapshot().tabs.first { it.type == TabType.NEWS }.enabled
        val edited = tabs.firstOrNull { it.type == TabType.NEWS }
        if (edited != null && edited.enabled != isSourceTabEnabled(account)) setSourceTabEnabled(account, edited.enabled)
        val seen = mutableSetOf<TabType>()
        val normalized = tabs.filter { it.type != TabType.FEED && seen.add(it.type) }.toMutableList()
        if (normalized.none { it.type == TabType.CHATS }) normalized.add(0, Tab(TabType.CHATS, true))
        normalized.first { it.type == TabType.CHATS }.enabled = true
        if (normalized.none { it.type == TabType.NEWS }) {
            val previous = getSnapshot().tabs.firstOrNull { it.type == TabType.NEWS }
            normalized.add(normalized.indexOfFirst { it.type == TabType.CHATS } + 1, previous?.copy() ?: Tab(TabType.NEWS, true))
        }
        pinSearchLast(normalized)
        val order = normalized.map { tab ->
            val enabled = if (tab.type == TabType.NEWS) inheritedNews else tab.enabled
            val prefix = if (enabled || tab.type == TabType.CHATS) "" else "!"
            "$prefix${tab.type.name}"
        }
        AppConfig.setMainTabsOrder(order.joinToString(","))
        tabsSnapshot = null
    }

}
