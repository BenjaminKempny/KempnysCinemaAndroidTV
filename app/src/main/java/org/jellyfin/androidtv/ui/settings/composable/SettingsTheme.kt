package org.jellyfin.androidtv.ui.settings.composable

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Typography
import org.jellyfin.androidtv.ui.base.TypographyDefaults

/**
 * Slightly larger list typography for the full-page settings so they read well at
 * 10-foot distance.
 */
private val SettingsPageTypography = Typography(
	listHeader = TypographyDefaults.ListHeader.copy(fontSize = 22.sp, lineHeight = 28.sp),
	listOverline = TypographyDefaults.ListOverline.copy(fontSize = 12.sp, lineHeight = 16.sp),
	listHeadline = TypographyDefaults.ListHeadline.copy(fontSize = 17.sp, lineHeight = 30.sp),
	listCaption = TypographyDefaults.ListCaption.copy(fontSize = 13.sp, lineHeight = 17.sp),
)

@Composable
fun SettingsTheme(
	fullPage: Boolean,
	content: @Composable () -> Unit,
) {
	val typography = if (fullPage) SettingsPageTypography else JellyfinTheme.typography

	JellyfinTheme(
		typography = typography,
		content = content,
	)
}
