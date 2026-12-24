package com.familyconnect.app.ui.common.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.familyconnect.app.ui.common.theme.AppShapes
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.familyconnect.app.BuildConfig
import com.familyconnect.app.ui.moments.feed.components.MediaImageEntryPoint
import dagger.hilt.android.EntryPointAccessors
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Picture version by user id, for me and the current Family members who have a profile picture. */
internal val LocalMemberAvatars = compositionLocalOf<Map<String, String>> { emptyMap() }

/** The signed-in Profile, or null when signed out. */
internal val LocalMyUserId = compositionLocalOf<String?> { null }

/** The initials of [text], covered by the profile picture of [userId] when there is one. */
@Composable
fun AppAvatar(text: String, modifier: Modifier = Modifier.size(44.dp), userId: String? = null) {
    Box(
        modifier.clip(AppShapes.small).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text.split(" ").filter { it.isNotEmpty() }.takeLast(2).joinToString("") { it.take(1) },
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.titleSmall,
        )
        AvatarPhoto(userId, LocalMemberAvatars.current[userId])
    }
}

/** Draws nothing without a picture, while it loads and when it cannot be loaded. */
@Composable
internal fun BoxScope.AvatarPhoto(userId: String?, version: String?) {
    if (userId == null || version == null || LocalInspectionMode.current) return
    val context = LocalContext.current.applicationContext
    val loader = remember(context) { avatarLoader(context) }
    val request = remember(context, userId, version) { avatarRequest(context, userId, version).build() }
    AsyncImage(
        model = request,
        imageLoader = loader,
        contentDescription = null,
        modifier = Modifier.matchParentSize(),
        contentScale = ContentScale.Crop,
    )
}

/** The picture for drawing outside Compose, or null when it cannot be loaded. */
internal suspend fun loadAvatar(context: Context, userId: String, version: String): Bitmap? {
    val app = context.applicationContext
    // A Canvas cannot draw a hardware bitmap.
    val request = avatarRequest(app, userId, version).allowHardware(false).build()
    return (avatarLoader(app).execute(request) as? SuccessResult)?.image?.toBitmap()
}

private fun avatarLoader(context: Context) =
    EntryPointAccessors.fromApplication(context, MediaImageEntryPoint::class.java).imageLoader()

private fun avatarRequest(context: Context, userId: String, version: String): ImageRequest.Builder {
    val url = BuildConfig.API_BASE_URL.toHttpUrl().newBuilder()
        .addPathSegments("v1/profiles")
        .addPathSegment(userId)
        .addPathSegment("avatar")
        .build()
    return ImageRequest.Builder(context)
        .data(url.toString())
        // Kept in memory only, so that a list does not load one picture per row. Leaving a Family or
        // signing out removes the version from the cache, and without a version nothing is drawn.
        .memoryCacheKey("avatar:$userId:$version")
        .diskCachePolicy(CachePolicy.DISABLED)
}
