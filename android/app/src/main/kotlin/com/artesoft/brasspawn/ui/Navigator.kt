package com.artesoft.brasspawn.ui

import androidx.compose.runtime.mutableStateListOf

/** Where in the app the player is. */
enum class Destination { MENU, PLAY_MENU, LOCAL_MENU, PLAY, ONLINE, PRIVATE, FRIENDS, RANKS, PROFILE, TACTICS, POSITIONAL, ENDGAMES, PROGRESS, SETTINGS, ABOUT, WATCH, GUESS, RUSH, BOARD, TODAY, PURCHASES }

/** The stack of screens. The first is always the menu. */
class Navigator {
    private data class Entry(val screen: Destination, val id: Long, val story: String? = null, val ply: Int? = null,
                             val line: BoardLine? = null, val flipped: Boolean = false, val showsScanner: Boolean = false, val purchaseReason: String? = null)
    private var sequence = 0L
    private val stack = mutableStateListOf(Entry(Destination.MENU, sequence))
    val entryID get() = stack.last().id
    internal var onPop: (Long) -> Unit = {}


    val storyID get() = stack.last().story
    val storyPly get() = stack.last().ply

    fun openStory(id: String, ply: Int?) {
        while (stack.size > 1) back()
        stack.add(Entry(Destination.TODAY, ++sequence, id, ply))
    }

    internal val boardLine get() = stack.last().line ?: BoardLine()
    val boardFlipped get() = stack.last().flipped
    internal fun openBoard(line: BoardLine = BoardLine(), flipped: Boolean = false) {
        if (current == Destination.BOARD) back()
        stack.add(Entry(Destination.BOARD, ++sequence, line = line, flipped = flipped))
    }
    val showsScanner get() = stack.last().showsScanner

    fun openScanner() {
        if (current != Destination.BOARD) openBoard()
        stack[stack.lastIndex] = stack.last().copy(showsScanner = true)
    }

    fun closeScanner() {
        if (showsScanner) stack[stack.lastIndex] = stack.last().copy(showsScanner = false)
    }

    val current: Destination get() = stack.last().screen
    val isMenu get() = current == Destination.MENU || current == Destination.PLAY_MENU || current == Destination.LOCAL_MENU
    val canGoBack: Boolean get() = stack.size > 1

    val purchaseReason get() = stack.last().purchaseReason

    fun openPurchases(reason: String) {
        if (current != Destination.PURCHASES) stack.add(Entry(Destination.PURCHASES, ++sequence, purchaseReason = reason))
    }

    fun open(destination: Destination) {
        if (current != destination) stack.add(Entry(destination, ++sequence))
    }

    fun back() {
        if (stack.size > 1) onPop(stack.removeAt(stack.lastIndex).id)
    }

    /** Straight to a screen from outside — an invitation link — over the menu alone. */
    fun reset(to: Destination) {
        while (stack.size > 1) back()
        if (to != Destination.MENU) open(to)
    }
}
