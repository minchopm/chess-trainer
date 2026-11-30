package com.artesoft.brasspawn.ui

import androidx.compose.runtime.mutableStateListOf

/** Where in the app the player is. */
enum class Destination { MENU, PLAY, ONLINE, TACTICS, POSITIONAL, ENDGAMES, PROGRESS, SETTINGS, ABOUT, WATCH, GUESS, RUSH, BOARD, TODAY, PURCHASES, SCAN }

/** The stack of screens. The first is always the menu. */
class Navigator {
    private data class Entry(val screen: Destination, val id: Long)
    private var sequence = 0L
    private val stack = mutableStateListOf(Entry(Destination.MENU, sequence))
    val entryID get() = stack.last().id
    internal var onPop: (Long) -> Unit = {}


    var boardLine: List<String> = emptyList()
        private set
    fun openBoard(line: List<String> = emptyList()) {
        boardLine = line
        open(Destination.BOARD)
    }
    val current: Destination get() = stack.last().screen
    val canGoBack: Boolean get() = stack.size > 1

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
