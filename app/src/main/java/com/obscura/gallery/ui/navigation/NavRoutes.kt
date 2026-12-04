package com.obscura.gallery.ui.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Typed navigation routes carrying lightweight identifiers instead of whole entity graphs or lists.
 */
sealed class Screen {
    object Lock : Screen()
    object Gallery : Screen()
    object Albums : Screen()
    data class AlbumDetail(val albumId: String) : Screen()
    data class Viewer(
        val mediaId: String,
        val albumId: String? = null,
        val orderedIds: List<String> = emptyList(),
        val isTrash: Boolean = false
    ) : Screen()
    data class Editor(val mediaId: String) : Screen()
    object Search : Screen()
    object Settings : Screen()
    data class SettingsSection(val sectionId: String) : Screen()
    object Camera : Screen()
    object IntruderLogs : Screen()
    object BackupRestore : Screen()
}

enum class BottomTab {
    PHOTOS,
    ALBUMS,
    SEARCH,
    SETTINGS
}

/**
 * Pure-Kotlin navigation back stack manager supporting tab switching, nested pushes,
 * in-place replacements, and predictive back popping.
 */
class BackStackController(initial: Screen = Screen.Gallery) {
    private val _entries = ArrayDeque<Screen>().apply { addLast(initial) }

    val entries: List<Screen>
        get() = _entries.toList()

    val current: Screen
        get() = _entries.last()

    val canPop: Boolean
        get() = _entries.size > 1

    fun navigate(screen: Screen) {
        if (_entries.lastOrNull() == screen) return
        _entries.addLast(screen)
    }

    fun switchTab(tabScreen: Screen) {
        _entries.clear()
        _entries.addLast(Screen.Gallery)
        if (tabScreen != Screen.Gallery) {
            _entries.addLast(tabScreen)
        }
    }

    fun replaceTop(screen: Screen) {
        if (_entries.isNotEmpty()) {
            _entries.removeLast()
        }
        _entries.addLast(screen)
    }

    fun pop(): Boolean {
        if (_entries.size <= 1) return false
        _entries.removeLast()
        return true
    }

    fun reset(root: Screen = Screen.Gallery) {
        _entries.clear()
        _entries.addLast(root)
    }
}

/**
 * Compose observable wrapper around [BackStackController].
 */
class VaultBackStack(initial: Screen = Screen.Gallery) {
    private val controller = BackStackController(initial)

    var current: Screen by mutableStateOf(controller.current)
        private set

    var canPop: Boolean by mutableStateOf(controller.canPop)
        private set

    private fun sync() {
        current = controller.current
        canPop = controller.canPop
    }

    fun navigate(screen: Screen) {
        controller.navigate(screen)
        sync()
    }

    fun switchTab(tabScreen: Screen) {
        controller.switchTab(tabScreen)
        sync()
    }

    fun replaceTop(screen: Screen) {
        controller.replaceTop(screen)
        sync()
    }

    fun pop(): Boolean {
        val popped = controller.pop()
        if (popped) sync()
        return popped
    }

    fun reset(root: Screen = Screen.Gallery) {
        controller.reset(root)
        sync()
    }
}
