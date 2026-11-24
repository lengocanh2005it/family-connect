package com.familyconnect.app.settings

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
internal class SettingsViewModel @Inject constructor() : ViewModel() {
    val title = "Cài đặt"
    val privacyTitle = "Quyền riêng tư"
    val privacyDescription = "Lorem ipsum dolor sit amet, consectetur adipiscing elit. Sed do eiusmod tempor incididunt ut labore et dolore magna aliqua."
    val sharingTitle = "Chia sẻ chủ động"
    val sharingDescription = "Lorem ipsum dolor sit amet, consectetur adipiscing elit."
}
