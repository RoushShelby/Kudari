package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.ProfileAvatarMode
import java.io.File

sealed interface ResolvedProfileAvatar {
    data class CustomFile(val filePath: String) : ResolvedProfileAvatar
    data class GooglePhoto(val url: String) : ResolvedProfileAvatar
    data object DefaultRallyWheel : ResolvedProfileAvatar
}

/**
 * Resolves which profile picture to display based on sign-in state and user preference:
 * - Local user (default): Grey rally steering wheel icon
 * - Signed-in Google user (AUTO): Google account profile photo (falls back to rally wheel if unavailable)
 * - Custom photo selected: User's locally stored photo from the Android Photo Picker
 * - RALLY_WHEEL override: Always shows the default grey rally steering wheel icon
 */
fun resolveProfileAvatar(
    isSignedIn: Boolean,
    googlePhotoUrl: String?,
    avatarMode: ProfileAvatarMode,
    customAvatarPath: String?
): ResolvedProfileAvatar {
    return when (avatarMode) {
        ProfileAvatarMode.RALLY_WHEEL -> ResolvedProfileAvatar.DefaultRallyWheel
        ProfileAvatarMode.CUSTOM -> {
            if (!customAvatarPath.isNullOrBlank()) {
                ResolvedProfileAvatar.CustomFile(customAvatarPath)
            } else if (isSignedIn && !googlePhotoUrl.isNullOrBlank()) {
                ResolvedProfileAvatar.GooglePhoto(googlePhotoUrl)
            } else {
                ResolvedProfileAvatar.DefaultRallyWheel
            }
        }
        ProfileAvatarMode.AUTO -> {
            if (isSignedIn && !googlePhotoUrl.isNullOrBlank()) {
                ResolvedProfileAvatar.GooglePhoto(googlePhotoUrl)
            } else {
                ResolvedProfileAvatar.DefaultRallyWheel
            }
        }
    }
}

@Composable
fun DriverProfileAvatar(
    isSignedIn: Boolean,
    googlePhotoUrl: String?,
    avatarMode: ProfileAvatarMode,
    customAvatarPath: String?,
    size: Dp = 48.dp,
    showEditBadge: Boolean = false,
    onClick: (() -> Unit)? = null,
    testTagName: String = "driver_profile_avatar",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val resolved = resolveProfileAvatar(
        isSignedIn = isSignedIn,
        googlePhotoUrl = googlePhotoUrl,
        avatarMode = avatarMode,
        customAvatarPath = customAvatarPath
    )
    val rallyWheelPainter = painterResource(id = R.drawable.ic_rally_steering_wheel)
    val contentDesc = stringResource(R.string.cd_profile_avatar)
    val borderColor = if (resolved is ResolvedProfileAvatar.DefaultRallyWheel) {
        MaterialTheme.colorScheme.outlineVariant
    } else {
        MaterialTheme.colorScheme.primary
    }

    Box(
        modifier = modifier
            .size(size)
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .testTag(testTagName),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.5.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            when (resolved) {
                is ResolvedProfileAvatar.CustomFile -> {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(File(resolved.filePath))
                            .crossfade(true)
                            .build(),
                        placeholder = rallyWheelPainter,
                        error = rallyWheelPainter,
                        fallback = rallyWheelPainter,
                        contentDescription = contentDesc,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                is ResolvedProfileAvatar.GooglePhoto -> {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(resolved.url)
                            .crossfade(true)
                            .build(),
                        placeholder = rallyWheelPainter,
                        error = rallyWheelPainter,
                        fallback = rallyWheelPainter,
                        contentDescription = contentDesc,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                ResolvedProfileAvatar.DefaultRallyWheel -> {
                    Image(
                        painter = rallyWheelPainter,
                        contentDescription = contentDesc,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        if (showEditBadge && onClick != null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(20.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.action_change_avatar),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(3.5.dp)
                )
            }
        }
    }
}
