package com.familyconnect.app.ui.moments.feed

import androidx.lifecycle.ViewModel
import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.MomentComment
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
internal class FeedViewModel @Inject constructor() : ViewModel() {
    val moments = listOf(
        Moment(
            id = "moment-1",
            author = "Lorem ipsum 03",
            caption = "Lorem ipsum dolor sit amet, consectetur adipiscing elit.\nSed do eiusmod tempor incididunt ut labore et dolore magna aliqua.",
            place = "Lorem ipsum dolor sit amet.",
            audience = "Lorem ipsum 01",
            audienceId = "friends",
            comments = listOf(
                MomentComment(id = "comment-1", text = "Lorem ipsum dolor sit amet."),
                MomentComment(id = "comment-2", text = "Consectetur adipiscing elit.", parentId = "comment-1"),
            ),
        ),
        Moment(
            id = "moment-2",
            author = "Lorem ipsum 04",
            caption = "Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo consequat.",
            place = null,
            audience = "Lorem ipsum 02",
            audienceId = "project",
            liked = true,
        ),
        Moment(
            id = "moment-3",
            author = "Lorem ipsum 05",
            caption = "Duis aute irure dolor in reprehenderit in voluptate velit esse cillum dolore eu fugiat nulla pariatur.",
            place = "Sed do eiusmod tempor.",
            audience = "Lorem ipsum 01",
            audienceId = "friends",
        ),
    )
    val visibleMoments get() = moments
}
