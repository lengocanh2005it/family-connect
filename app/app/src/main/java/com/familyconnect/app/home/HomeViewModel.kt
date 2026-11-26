package com.familyconnect.app.home

import androidx.lifecycle.ViewModel
import com.familyconnect.app.model.MapMember
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
internal class HomeViewModel @Inject constructor() : ViewModel() {
    val mapMembers = (3..6).map { index ->
        MapMember(
            id = "contact-${index - 2}",
            name = "Lorem ipsum %02d".format(index),
            place = "Dolor sit amet.",
            freshness = "Lorem ipsum.",
        )
    }
    val visibleMembers get() = mapMembers
}
