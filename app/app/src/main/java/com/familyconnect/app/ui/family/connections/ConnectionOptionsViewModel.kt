package com.familyconnect.app.ui.family.connections

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
internal class ConnectionOptionsViewModel @Inject constructor() : ViewModel() {
    val title = "New connection"
    val description = "Lorem ipsum dolor sit amet."
}
