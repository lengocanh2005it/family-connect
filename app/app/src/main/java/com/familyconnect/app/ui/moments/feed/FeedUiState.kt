package com.familyconnect.app.ui.moments.feed

import com.familyconnect.app.model.Moment

internal sealed interface FeedUiState {
    val moments: List<Moment> get() = emptyList()
    val myProfileId: String?
    val deletingId: String?

    data class Loading(
        override val myProfileId: String? = null,
        override val deletingId: String? = null,
    ) : FeedUiState

    data class Content(
        override val moments: List<Moment>,
        val refreshing: Boolean = false,
        val loadingMore: Boolean = false,
        val canLoadMore: Boolean = false,
        val error: String? = null,
        override val myProfileId: String? = null,
        override val deletingId: String? = null,
    ) : FeedUiState

    data class Empty(
        val noFamily: Boolean = false,
        override val myProfileId: String? = null,
        override val deletingId: String? = null,
    ) : FeedUiState

    data class Error(
        val message: String,
        override val myProfileId: String? = null,
        override val deletingId: String? = null,
    ) : FeedUiState
}
