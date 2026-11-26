package com.familyconnect.app.family.connections

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
internal class ConnectionOptionsViewModel @Inject constructor() : ViewModel() {
    val title = "Kết nối mới"
    val description = "Lorem ipsum dolor sit amet."
}
