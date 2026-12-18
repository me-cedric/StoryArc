package app.storyarc.core.model

/**
 * A configured Audiobookshelf server. The token is the login's bearer token; the password is
 * used once and never kept. iOS's `AudiobookshelfAccount` is the same value.
 */
data class AudiobookshelfAccount(val address: String, val user: String, val token: String)
