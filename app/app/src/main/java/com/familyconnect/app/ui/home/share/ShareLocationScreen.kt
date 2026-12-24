package com.familyconnect.app.ui.home.share

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.core.location.ShareForegroundService
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppSegmentedControl
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun ShareLocationScreen(
    vm: ShareLocationViewModel,
    onBack: () -> Unit,
    onStarted: (toast: String?) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val started by vm.started.collectAsStateWithLifecycle()
    val startedToast = started?.toast?.resolve()
    LaunchedEffect(started, startedToast) { started?.let { onStarted(startedToast) } }
    val context = LocalContext.current
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun start() {
        val precise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        vm.start(hasPermission = precise || granted(Manifest.permission.ACCESS_COARSE_LOCATION), precise = precise)
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (ShareForegroundService.notificationsVisible(context)) start() else vm.notificationsUnavailable()
    }
    ShareLocationContent(
        state = state,
        onBack = onBack,
        onSelectDuration = vm::selectDuration,
        onSelectExact = vm::selectExactTime,
        onExactDate = vm::setExactDate,
        onExactTime = vm::setExactTime,
        onToggleMember = vm::toggleMember,
        onToggleEveryone = vm::toggleEveryone,
        onRetry = vm::retry,
        onKeepInBackground = vm::setKeepInBackground,
        onStart = {
            val keepInBackground = (state as? ShareLocationUiState.Editing)?.keepInBackground == true
            when {
                !keepInBackground || ShareForegroundService.notificationsVisible(context) -> start()
                Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS) ->
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> vm.notificationsUnavailable()
            }
        },
    )
}

@Composable
internal fun ShareLocationContent(
    state: ShareLocationUiState,
    onBack: () -> Unit,
    onSelectDuration: (ShareDuration) -> Unit,
    onSelectExact: () -> Unit,
    onExactDate: (LocalDate) -> Unit,
    onExactTime: (LocalTime) -> Unit,
    onToggleMember: (String) -> Unit,
    onToggleEveryone: () -> Unit,
    onRetry: () -> Unit,
    onKeepInBackground: (Boolean) -> Unit,
    onStart: () -> Unit,
) {
    val editing = state as? ShareLocationUiState.Editing
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
    ) {
        AppHeader(title = stringResource(R.string.share_location_title), onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = AppSpacing.regular, top = AppSpacing.small, end = AppSpacing.regular),
        ) {
            when (state) {
                ShareLocationUiState.Loading -> LoadingBody()
                is ShareLocationUiState.Error -> ErrorBody(state.message.resolve(), onRetry)
                is ShareLocationUiState.Editing -> {
                    SectionLabel(stringResource(R.string.sharing_ends))
                    StopCard(state, onSelectDuration, onSelectExact, onExactDate, onExactTime)
                    if (BuildConfig.BACKGROUND_SHARING) {
                        BackgroundCard(state.keepInBackground, onKeepInBackground, Modifier.padding(top = AppSpacing.medium))
                    }
                    Text(
                        stringResource(R.string.share_privacy_statement) + " " + stringResource(
                            if (state.keepInBackground) R.string.share_background_notice else R.string.share_foreground_notice,
                        ),
                        modifier = Modifier.padding(start = AppSpacing.tiny, top = AppSpacing.medium, end = AppSpacing.tiny),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RecipientsSection(state.members, state.selectedIds, state.everyone, onToggleMember, onToggleEveryone)
                }
            }
        }
        editing?.startError?.let {
            Text(
                it.resolve(),
                modifier = Modifier.fillMaxWidth().padding(start = AppSpacing.regular, top = AppSpacing.small, end = AppSpacing.regular),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        PrimaryActionBar(
            label = if (editing?.isStarting == true) stringResource(R.string.share_starting) else startLabel(editing),
            enabled = editing?.canStart == true,
            onStart = onStart,
        )
    }
}

@Composable
private fun startLabel(state: ShareLocationUiState.Editing?): String {
    val count = state?.selectedIds?.size ?: 0
    return when {
        state == null || count == 0 -> stringResource(R.string.share_choose_who)
        state.everyone -> stringResource(R.string.share_with_everyone)
        else -> pluralStringResource(R.plurals.share_with_people, count, count)
    }
}

@Composable
private fun BackgroundCard(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    ShareCard(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                .padding(horizontal = AppSpacing.regular, vertical = AppSpacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.share_keep_in_background),
                modifier = Modifier.weight(1f).padding(end = AppSpacing.medium),
                style = MaterialTheme.typography.bodyLarge,
            )
            Switch(checked = checked, onCheckedChange = null)
        }
    }
}

@Composable
private fun StopCard(
    state: ShareLocationUiState.Editing,
    onSelectDuration: (ShareDuration) -> Unit,
    onSelectExact: () -> Unit,
    onExactDate: (LocalDate) -> Unit,
    onExactTime: (LocalTime) -> Unit,
) {
    val expiry = state.expiry
    val options = ShareDuration.entries.map { stringResource(it.labelRes) } + stringResource(R.string.share_custom)
    val selected = when (expiry) {
        is ShareExpiry.After -> ShareDuration.entries.indexOf(expiry.duration)
        is ShareExpiry.At -> options.lastIndex
    }
    ShareCard {
        AppSegmentedControl(
            options = options,
            selectedIndex = selected,
            onSelect = { index -> if (index == options.lastIndex) onSelectExact() else onSelectDuration(ShareDuration.entries[index]) },
            modifier = Modifier.padding(AppSpacing.small),
        )
        when (expiry) {
            is ShareExpiry.After -> {
                val lifecycle = LocalLifecycleOwner.current.lifecycle
                var now by remember { mutableStateOf(LocalTime.now()) }
                LaunchedEffect(lifecycle) {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        while (isActive) {
                            val current = LocalTime.now()
                            now = current
                            delay(60_000L - current.second * 1_000L - current.nano / 1_000_000L)
                        }
                    }
                }
                val endsAt = now.plusMinutes(expiry.duration.minutes).format(DateTimeFormatter.ofPattern("HH:mm"))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = AppSpacing.regular, end = AppSpacing.regular, top = AppSpacing.tiny, bottom = AppSpacing.medium),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.share_ends), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.share_around_time, endsAt), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                }
            }
            is ShareExpiry.At -> {
                ExactTimeRows(dateTime = expiry.dateTime, onDate = onExactDate, onTime = onExactTime)
                state.expiryError?.let { error ->
                    Text(
                        error.resolve(),
                        modifier = Modifier.padding(start = AppSpacing.regular, end = AppSpacing.regular, bottom = AppSpacing.medium),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}
