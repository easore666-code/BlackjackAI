package com.example.blackjackai

/**
 * True while one of our own activities (the dashboard or the stats page) is resumed.
 * The capture service skips OCR then, so the app's own text can never be mistaken for the
 * table, even when the statistics list is scrolled and its title is off-screen.
 */
object AppUiState {
    @Volatile var foreground: Boolean = false
}
