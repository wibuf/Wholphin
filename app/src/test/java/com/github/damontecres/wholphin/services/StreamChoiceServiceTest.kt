package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.SeriesTrackChoiceDao
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.ActivationFlag
import com.github.damontecres.wholphin.data.model.ItemPlayback
import com.github.damontecres.wholphin.data.model.JellyfinUserPreferences
import com.github.damontecres.wholphin.data.model.SeriesTrackChoice
import com.github.damontecres.wholphin.data.model.SeriesTrackChoiceType
import com.github.damontecres.wholphin.data.model.TrackFlag
import com.github.damontecres.wholphin.data.model.ServerUserConfig
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.DefaultUserConfiguration
import com.github.damontecres.wholphin.preferences.SubtitleModePreference
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.preferences.UserProfileSettings
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode
import org.junit.Assert
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class StreamChoiceServiceTest(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                TestInput(
                    null,
                    SubtitlePlaybackMode.NONE,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.NONE,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    plc = plc(subtitleLang = "spa"),
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    userSubtitleLang = "spa",
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    plc = plc(subtitlesDisabled = true),
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.DISABLED),
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.UNSPECIFIED),
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.ALWAYS,
                    userSubtitleLang = "eng",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, forced = true),
                            subtitle(1, "eng", default = false, forced = false),
                        ),
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.ALWAYS,
                    userSubtitleLang = null,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, forced = true),
                            subtitle(1, "eng", default = false, forced = false),
                        ),
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.SMART,
                    userSubtitleLang = "eng",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, forced = true),
                            subtitle(1, "eng", default = false, forced = false),
                        ),
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.ONLY_FORCED,
                    userSubtitleLang = "eng",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, forced = true),
                            subtitle(1, "eng", default = false, forced = false),
                        ),
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.NONE,
                    userSubtitleLang = "eng",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, forced = true),
                            subtitle(1, "eng", default = false, forced = false),
                        ),
                ),
            )
    }
}

@RunWith(Parameterized::class)
class TestStreamChoiceServiceDefault(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                TestInput(
                    0,
                    SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    userSubtitleLang = null,
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", true),
                        ),
                    userSubtitleLang = null,
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", false),
                            subtitle(1, "spa", true),
                        ),
                    userSubtitleLang = null,
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", false),
                            subtitle(1, "spa", false),
                        ),
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true),
                            subtitle(1, "spa", false),
                        ),
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    itemPlayback = itemPlayback(subtitleIndex = 1),
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true),
                            subtitle(1, "spa", false),
                        ),
                    plc = plc(subtitleLang = "spa"),
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    plc = plc(subtitleLang = "spa"),
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    plc = plc(subtitlesDisabled = true),
                ),
            )
    }
}

@RunWith(Parameterized::class)
class TestStreamChoiceServiceSmart(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                TestInput(
                    0,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    streamAudioLang = null,
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    streamAudioLang = "eng",
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", false),
                            subtitle(1, "spa", false),
                        ),
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", false),
                            subtitle(1, "spa", false),
                        ),
                    streamAudioLang = "eng",
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.SMART,
                    userSubtitleLang = "eng",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", false),
                            subtitle(1, "spa", false),
                        ),
                    streamAudioLang = "spa",
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true),
                            subtitle(1, "spa", false),
                        ),
                    streamAudioLang = "eng",
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", false),
                            subtitle(1, "spa", false),
                        ),
                    streamAudioLang = "spa",
                    plc = plc(subtitleLang = "spa"),
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", false),
                            subtitle(1, "spa", false),
                        ),
                    streamAudioLang = "spa",
                    plc = plc(subtitlesDisabled = true),
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    streamAudioLang = "eng",
                    userSubtitleLang = "spa",
                    userAudioLang = "spa",
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", true),
                            subtitle(1, "spa", false),
                        ),
                    streamAudioLang = "eng",
                    userSubtitleLang = "spa",
                    userAudioLang = "eng",
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", false),
                            subtitle(1, "spa", false),
                        ),
                    streamAudioLang = "eng",
                    userSubtitleLang = "spa",
                    userAudioLang = null,
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", false),
                            subtitle(1, "eng", true),
                            subtitle(2, "spa", false),
                        ),
                    streamAudioLang = "eng",
                    userSubtitleLang = "eng",
                    userAudioLang = null,
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng"),
                            subtitle(1, "spa"),
                        ),
                    streamAudioLang = "spa",
                    userSubtitleLang = "spa",
                    userAudioLang = null,
                ),
            )
    }
}

@RunWith(Parameterized::class)
class TestStreamChoiceServiceOnlyForced(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                TestInput(
                    null,
                    SubtitlePlaybackMode.ONLY_FORCED,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = false),
                            subtitle(1, "spa", forced = false),
                        ),
                    streamAudioLang = "eng",
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.ONLY_FORCED,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = false),
                            subtitle(1, "spa", forced = false),
                        ),
                    streamAudioLang = "eng",
                    itemPlayback = itemPlayback(subtitleIndex = 1),
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.ONLY_FORCED,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = false),
                            subtitle(1, "spa", forced = false),
                        ),
                    streamAudioLang = "eng",
                    plc = plc(subtitleLang = "eng"),
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.ONLY_FORCED,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = false),
                            subtitle(1, "spa", forced = false),
                        ),
                    streamAudioLang = "eng",
                    plc = plc(subtitlesDisabled = true),
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.ONLY_FORCED,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true),
                            subtitle(1, "spa", forced = false),
                        ),
                    streamAudioLang = "eng",
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.ONLY_FORCED,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = false),
                            subtitle(1, "spa", forced = true),
                        ),
                    streamAudioLang = "eng",
                ),
                TestInput(
                    1,
                    SubtitlePlaybackMode.ONLY_FORCED,
                    userSubtitleLang = null,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = false),
                            subtitle(1, "spa", forced = true),
                        ),
                    streamAudioLang = "eng",
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.NONE,
                    userSubtitleLang = null,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true),
                            subtitle(1, "spa", forced = false),
                        ),
                    streamAudioLang = "eng",
                    plc = plc(subtitlesOnlyForced = true),
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.DEFAULT,
                    userSubtitleLang = null,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true),
                            subtitle(1, "spa", forced = true),
                        ),
                    streamAudioLang = "eng",
                    plc = plc(subtitlesOnlyForced = true),
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.DEFAULT,
                    userSubtitleLang = "eng",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true),
                            subtitle(1, "spa", forced = false),
                        ),
                    streamAudioLang = "eng",
                    plc = plc(subtitlesOnlyForced = true),
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.NONE,
                    userSubtitleLang = null,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = false),
                            subtitle(1, "spa", forced = false),
                        ),
                    streamAudioLang = "eng",
                    plc = plc(subtitlesOnlyForced = true),
                ),
            )
    }
}

@RunWith(Parameterized::class)
class TestStreamChoiceServiceMultipleChoices(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                TestInput(
                    1,
                    SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true, default = true),
                            subtitle(1, "eng", false),
                            subtitle(2, "eng", false),
                        ),
                ),
                TestInput(
                    2,
                    SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true, default = false),
                            subtitle(1, "eng", false),
                            subtitle(2, "eng", default = true),
                        ),
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true, default = false),
                            subtitle(1, "eng", false),
                            subtitle(2, "eng", default = true),
                        ),
                    userAudioLang = null,
                ),
                TestInput(
                    2,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true, default = false),
                            subtitle(1, "eng", false),
                            subtitle(2, "eng", default = true),
                        ),
                    userSubtitleLang = null,
                    userAudioLang = null,
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true, default = false),
                            subtitle(1, "eng", false),
                            subtitle(2, "eng", default = true),
                        ),
                    userSubtitleLang = "spa",
                    userAudioLang = null,
                ),
                TestInput(
                    2,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true, default = true),
                            subtitle(1, "eng", false),
                            subtitle(2, "eng", default = true),
                        ),
                    userSubtitleLang = "eng",
                    userAudioLang = null,
                    streamAudioLang = "spa",
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true, default = true),
                            subtitle(1, "eng", false),
                            subtitle(2, "eng", default = true),
                        ),
                    userSubtitleLang = "eng",
                    userAudioLang = "eng",
                    streamAudioLang = "eng",
                ),
                TestInput(
                    null,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true, default = false),
                            subtitle(1, "eng", false),
                            subtitle(2, "eng", default = true),
                        ),
                    userSubtitleLang = "spa",
                    userAudioLang = "eng",
                    streamAudioLang = "spa",
                ),
                TestInput(
                    0,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "spa", forced = true, default = false),
                            subtitle(1, "spa", false),
                            subtitle(2, "spa", default = true),
                        ),
                    userSubtitleLang = "spa",
                    userAudioLang = "eng",
                    streamAudioLang = "eng",
                ),
                TestInput(
                    2,
                    SubtitlePlaybackMode.SMART,
                    subtitles =
                        listOf(
                            subtitle(0, "spa", forced = true, default = false),
                            subtitle(1, "spa", false),
                            subtitle(2, "spa", default = true),
                        ),
                    userSubtitleLang = "spa",
                    userAudioLang = "",
                    streamAudioLang = "eng",
                ),
                TestInput(
                    2,
                    SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true, default = false),
                            subtitle(1, "eng", false),
                            subtitle(2, "eng", default = true),
                        ),
                    userSubtitleLang = null,
                    userAudioLang = null,
                ),
            )
    }
}

/**
 * Tests for client-side "Only Forced" override (TrackIndex.ONLY_FORCED).
 * This tests the findForcedTrack function with user subtitle language preference.
 */
@RunWith(Parameterized::class)
class TestStreamChoiceServiceOnlyForcedClientOverride(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                // Test 1: Prefer user's subtitle language preference for forced tracks
                TestInput(
                    expectedIndex = 1, // spa forced track (matches user pref)
                    userSubtitleMode = null,
                    userSubtitleLang = "spa",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true),
                            subtitle(1, "spa", forced = true),
                        ),
                    streamAudioLang = "eng",
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.ONLY_FORCED),
                ),
                // Test 2: User subtitle preference matches Signs track via title (not forced flag)
                TestInput(
                    expectedIndex = 0, // eng signs track via title detection
                    userSubtitleMode = null,
                    userSubtitleLang = "eng",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = false, title = "Signs & Songs"),
                            subtitle(1, "spa", forced = true),
                        ),
                    streamAudioLang = "jpn", // different from subtitle pref
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.ONLY_FORCED),
                ),
                // Test 3: Falls back to audio-matching forced when no preference match
                TestInput(
                    expectedIndex = 0, // eng forced (audio match, step 2)
                    userSubtitleMode = null,
                    userSubtitleLang = "spa", // no spa forced exists
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true), // matches audio
                            subtitle(1, "und", forced = true),
                        ),
                    streamAudioLang = "eng",
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.ONLY_FORCED),
                ),
                // Test 4: Falls back to audio-matching signs when user pref has no match
                TestInput(
                    expectedIndex = 0, // eng signs (audio match fallback)
                    userSubtitleMode = null,
                    userSubtitleLang = "fre", // user prefers French, no French forced exists
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = false, title = "Signs & Songs"), // matches audio
                            subtitle(1, "spa", forced = true),
                        ),
                    streamAudioLang = "eng",
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.ONLY_FORCED),
                ),
                // Test 5: Use audio language for signs/songs when NO subtitle preference
                TestInput(
                    expectedIndex = 0, // eng signs track matching audio
                    userSubtitleMode = null,
                    userSubtitleLang = null, // no preference
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = false, title = "Signs & Songs"),
                            subtitle(1, "spa", forced = true),
                        ),
                    streamAudioLang = "eng",
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.ONLY_FORCED),
                ),
                // Test 6: Unknown language forced track with no preference
                TestInput(
                    expectedIndex = 0, // unknown forced track
                    userSubtitleMode = null,
                    userSubtitleLang = null,
                    subtitles =
                        listOf(
                            subtitle(0, null, forced = true), // unknown/null language
                            subtitle(1, "spa", forced = false),
                        ),
                    streamAudioLang = "eng",
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.ONLY_FORCED),
                ),
                // Test 7: Unknown language forced track when no audio match
                TestInput(
                    expectedIndex = 0, // unknown forced track (step 3)
                    userSubtitleMode = null,
                    userSubtitleLang = null,
                    subtitles =
                        listOf(
                            subtitle(0, "und", forced = true), // unknown language forced
                            subtitle(1, "spa", forced = false),
                        ),
                    streamAudioLang = "eng", // no eng tracks exist
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.ONLY_FORCED),
                ),
                // Test 8: No matching forced track returns null (not irrelevant language)
                TestInput(
                    expectedIndex = null, // no forced track matches - return null instead of wrong language
                    userSubtitleMode = null,
                    userSubtitleLang = "eng",
                    subtitles =
                        listOf(
                            subtitle(0, "chi", forced = true), // Chinese forced - wrong language
                            subtitle(1, "spa", forced = true), // Spanish forced - wrong language
                        ),
                    streamAudioLang = "eng", // audio is English, no English forced
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.ONLY_FORCED),
                ),
            )
    }
}

/**
 * Tests for client-side "Only Forced" override (TrackIndex.ONLY_FORCED).
 * This tests the findForcedTrack function with user subtitle language preference.
 */
@RunWith(Parameterized::class)
class TestStreamChoiceServiceAppPreferences(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    userSubtitleLang = "spa",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true),
                            subtitle(1, "spa"),
                        ),
                    streamAudioLang = "eng",
                    itemPlayback = null,
                    appSubtitleLang = UserProfileSettings.USE_USER_PROFILE,
                ),
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    userSubtitleLang = "spa",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true),
                            subtitle(1, "spa"),
                        ),
                    streamAudioLang = "eng",
                    itemPlayback = null,
                    appSubtitleLang = "eng",
                ),
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    userSubtitleLang = "spa",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true),
                            subtitle(1, "spa"),
                        ),
                    streamAudioLang = "eng",
                    itemPlayback = null,
                    appSubtitleLang = "spa",
                ),
                TestInput(
                    expectedIndex = 1, // ItemPlayback
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    userSubtitleLang = "spa",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true),
                            subtitle(1, "spa"),
                        ),
                    streamAudioLang = "eng",
                    itemPlayback = itemPlayback(subtitleIndex = 1),
                    appSubtitleLang = "spa",
                ),
            )
    }
}

/**
 * Tests for the subtitle track keyword priority preferences (preferred/avoided keywords)
 */
@RunWith(Parameterized::class)
class TestStreamChoiceServiceKeywords(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                // Preferred keyword outranks the default flag in ALWAYS mode
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                            subtitle(1, "eng", title = "Full Dialogue"),
                        ),
                    preferredKeywords = "full",
                ),
                // Fork: a series' remembered choice of only a language (converted from the old
                // per-series setting) follows the keywords, not the default flag
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    streamAudioLang = "jpn",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                            subtitle(1, "eng", title = "Full Dialogue"),
                        ),
                    plc = plc(subtitleLang = "eng"),
                    preferredKeywords = "full, dialogue, eng",
                    avoidedKeywords = "signs, songs, forced, foreign, dub, commentary, ext",
                ),
                // ...and without keywords it stays as upstream: the default-flagged track
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    streamAudioLang = "jpn",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                            subtitle(1, "eng", title = "Full Dialogue"),
                        ),
                    plc = plc(subtitleLang = "eng"),
                ),
                // A full track picked by hand (it was the default) stays the pick on an episode
                // whose default track is signs
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    streamAudioLang = "jpn",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                            subtitle(1, "eng", title = "Full Dialogue"),
                        ),
                    plc = pickedSubtitle("Full Dialogue", relativeIndex = 0, TrackFlag.DEFAULT),
                    preferredKeywords = "full, dialogue, eng",
                    avoidedKeywords = "signs, songs, forced, foreign, dub, commentary, ext",
                ),
                // A signs track picked on purpose stands, whatever the keywords say
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    streamAudioLang = "jpn",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                            subtitle(1, "eng", title = "Full Dialogue"),
                        ),
                    plc = pickedSubtitle("Signs & Songs", relativeIndex = 0, TrackFlag.DEFAULT, TrackFlag.SIGNS),
                    preferredKeywords = "full, dialogue, eng",
                    avoidedKeywords = "signs, songs, forced, foreign, dub, commentary, ext",
                ),
                // "Only forced" for a series: a group tag mentioning songs doesn't make a full
                // track a signs track
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    streamAudioLang = "jpn",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", title = "Full Subtitles [MTBB (Hakoniwa songs)]"),
                            subtitle(1, "eng", title = "Signs & Songs"),
                        ),
                    plc = plc(subtitlesOnlyForced = true),
                ),
                // Avoided keyword demotes the default-flagged track in ALWAYS mode
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                            subtitle(1, "eng", title = "Full Dialogue"),
                        ),
                    avoidedKeywords = "signs",
                ),
                // No keywords configured keeps the existing behavior (regression check)
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                            subtitle(1, "eng", title = "Full Dialogue"),
                        ),
                ),
                // Preferred keyword match qualifies a non-default track in DEFAULT mode
                // (Japanese audio, as with most anime)
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    streamAudioLang = "jpn",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                            subtitle(1, "eng", title = "Full Dialogue"),
                        ),
                    preferredKeywords = "full",
                ),
                // DEFAULT mode without keywords still picks the default-flagged track
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                            subtitle(1, "eng", title = "Full Dialogue"),
                        ),
                ),
                // Keywords apply in SMART mode when audio differs from preferred language
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.SMART,
                    streamAudioLang = "jpn",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                            subtitle(1, "eng", title = "Full Dialogue"),
                        ),
                    preferredKeywords = "full",
                    avoidedKeywords = "signs, songs",
                ),
                // Avoided keywords never exclude: the only candidate still plays
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                        ),
                    avoidedKeywords = "signs",
                ),
                // Keyword matching is case-insensitive and ignores extra whitespace
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "SIGNS/SONGS"),
                            subtitle(1, "eng", title = "FULL SUBTITLES"),
                        ),
                    preferredKeywords = " Full , dialogue ",
                ),
                // Both keyword lists set: preferred match outranks unmatched, avoided sorts last
                TestInput(
                    expectedIndex = 2,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                            subtitle(1, "eng", title = "Commentary"),
                            subtitle(2, "eng", title = "Full Dialogue"),
                        ),
                    preferredKeywords = "full",
                    avoidedKeywords = "signs",
                ),
                // Keywords only reorder within the language preference, not across languages
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    userSubtitleLang = "eng",
                    subtitles =
                        listOf(
                            subtitle(0, "spa", title = "Full Dialogue"),
                            subtitle(1, "eng", title = "Signs & Songs"),
                        ),
                    preferredKeywords = "full",
                ),
                // Tracks without a title are unaffected by keywords
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true),
                            subtitle(1, "eng"),
                        ),
                    avoidedKeywords = "signs",
                ),
            )
    }
}

/**
 * Edge cases prompted by a report that playback fails on items where no subtitle
 * carries a configured keyword. These probe exactly when the keyword preferences
 * turn a subtitle ON, since force-enabling an image-based (PGS/VOBSUB) track makes
 * the server burn it in and can break playback.
 *
 * The equivalence cases (no keyword matches any track) assert the selection is
 * identical to stock behavior, so a green run rules the selector OUT as the cause
 * for "no tagged subtitle" items and points downstream to subtitle rendering.
 */
@RunWith(Parameterized::class)
class TestStreamChoiceServiceKeywordEdgeCases(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                // No subtitle tracks at all, keywords set -> null, must not crash
                TestInput(
                    expectedIndex = null,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles = emptyList(),
                    preferredKeywords = "full",
                    avoidedKeywords = "signs",
                ),
                // DEFAULT mode, no track matches a keyword and none is flagged
                // default/forced -> null, same as stock (no spurious subtitle)
                TestInput(
                    expectedIndex = null,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", title = "Full Dialogue"),
                            subtitle(1, "spa"),
                        ),
                    preferredKeywords = "commentary",
                    avoidedKeywords = "signs",
                ),
                // ALWAYS mode, no keyword match -> same track stock would pick (index 0)
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", title = "Dialogue"),
                            subtitle(1, "spa"),
                        ),
                    preferredKeywords = "full",
                    avoidedKeywords = "signs",
                ),
                // SMART mode, audio differs from preferred sub language, no keyword
                // match -> picks preferred-language track exactly as stock does
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.SMART,
                    streamAudioLang = "jpn",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true),
                            subtitle(1, "spa"),
                        ),
                    preferredKeywords = "full",
                ),
                // Owner's screen (2026-11-21): "English [Forced]" is flagged default and forced;
                // with GooseFlix's keywords the full "English" track must win, not the forced one.
                // The [Forced] tag counts for the avoided "forced" (a tag that is exactly one
                // avoided word), unlike group tags such as "[Official+Signs]"
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", title = "English"),
                            subtitle(1, "eng", default = true, forced = true, title = "English [Forced]"),
                            subtitle(2, "eng", sdh = true, title = "English [SDH]"),
                            subtitle(3, "ara", title = "العربية"),
                            subtitle(4, "por", title = "Português"),
                        ),
                    preferredKeywords = "full, dialogue, eng",
                    avoidedKeywords = "signs, songs, forced, foreign, dub, commentary, ext",
                ),
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", title = "English"),
                            subtitle(1, "eng", default = true, forced = true, title = "English [Forced]"),
                            subtitle(2, "eng", sdh = true, title = "English [SDH]"),
                        ),
                    preferredKeywords = "full, dialogue, eng",
                    avoidedKeywords = "signs, songs, forced, foreign, dub, commentary, ext",
                ),
                // Flagged forced with a plain title: the flag counts for the avoided "forced"
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, forced = true, title = "English"),
                            subtitle(1, "eng", title = "English"),
                        ),
                    preferredKeywords = "full, dialogue, eng",
                    avoidedKeywords = "signs, songs, forced, foreign, dub, commentary, ext",
                ),
                // Avoided keyword must NOT exclude: the only track still plays
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", title = "Signs & Songs"),
                        ),
                    avoidedKeywords = "signs",
                ),
                // Avoided keyword must NOT drop an otherwise-default subtitle in DEFAULT mode
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, title = "Signs & Songs"),
                        ),
                    avoidedKeywords = "signs",
                ),
                // BEHAVIOR CHANGE: DEFAULT mode force-enables a keyword-matched track
                // that stock would leave OFF (no default/forced flag). This is the one
                // case where the feature turns a subtitle on; the prime suspect if that
                // track is image-based and burn-in transcode fails.
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    streamAudioLang = "jpn",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", title = "Full Dialogue"),
                            subtitle(1, "eng", title = "Signs & Songs"),
                        ),
                    preferredKeywords = "full",
                ),
                // ...and the same with English audio: keywords apply whatever the audio language
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    streamAudioLang = "eng",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", title = "English"),
                            subtitle(1, "eng", title = "Signs & Songs"),
                        ),
                    preferredKeywords = "full, dialogue, eng",
                ),
                // Violet Evergarden S1E9 with English audio: the full track, not the forced
                // Signs/Songs track
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.DEFAULT,
                    streamAudioLang = "eng",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", title = "Full Subtitles [SCY]"),
                            subtitle(1, "eng", forced = true, title = "Signs/Songs [SCY]"),
                        ),
                    preferredKeywords = "full, dialogue, eng",
                    avoidedKeywords = "signs, songs, forced, foreign, dub, commentary, ext",
                ),
                // Keywords match the start of a word: "eng" finds "English", not "Bengali"
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    userSubtitleLang = null,
                    subtitles =
                        listOf(
                            subtitle(0, "ben", title = "Bengali"),
                            subtitle(1, "eng", title = "English [CR]"),
                        ),
                    preferredKeywords = "eng",
                ),
                // Avoided keywords skip [group tags]: "songs" in a group name isn't a signs track
                TestInput(
                    expectedIndex = 0,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", title = "Full Subtitles [MTBB (Hakoniwa songs)]"),
                            subtitle(1, "eng", default = true),
                        ),
                    preferredKeywords = "full",
                    avoidedKeywords = "signs, songs",
                ),
                // Equal keyword scores go to the track without hearing-impaired extras,
                // even when the CC track carries the default flag
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, hearingImpaired = true, title = "English (CC)"),
                            subtitle(1, "eng", title = "English"),
                        ),
                    preferredKeywords = "full, dialogue, eng",
                ),
                // The survey's lists on a typical WEB-DL release: untitled full track (shown
                // by Jellyfin as "English - Default - ASS"), forced signs, and dubtitles
                TestInput(
                    expectedIndex = 1,
                    userSubtitleMode = SubtitlePlaybackMode.ALWAYS,
                    streamAudioLang = "jpn",
                    subtitles =
                        listOf(
                            subtitle(0, "eng", forced = true, title = "Forced (Signs only)"),
                            subtitle(1, "eng", default = true, displayTitle = "English - Default - ASS"),
                            subtitle(2, "eng", hearingImpaired = true, title = "Dubtitle (SDH)"),
                        ),
                    preferredKeywords = "full, dialogue, eng",
                    avoidedKeywords = "signs, songs, forced, foreign, dub, commentary, ext",
                ),
            )
    }
}

data class TestInput(
    val expectedIndex: Int?,
    val userSubtitleMode: SubtitlePlaybackMode?,
    val userAudioLang: String? = "eng",
    val userSubtitleLang: String? = "eng",
    val streamAudioLang: String? = "eng",
    val subtitles: List<MediaStream>,
    val itemPlayback: ItemPlayback? = null,
    val plc: List<SeriesTrackChoice> = emptyList(),
    val appAudioLang: String = UserProfileSettings.USE_USER_PROFILE,
    val appSubtitleLang: String = UserProfileSettings.USE_USER_PROFILE,
    val appSubtitleMode: SubtitleModePreference = SubtitleModePreference.USE_USER_PROFILE,
    val preferredKeywords: String = "",
    val avoidedKeywords: String = "",
) {
    override fun toString(): String = "test(mode=$userSubtitleMode, subtitles=${subtitles.map { it.toShortString() }})"
}

private fun MediaStream.toShortString(): String = "$type(index=$index, lang=$language, default=$isDefault, forced=$isForced)"

fun mockServerRepo(
    audioLang: String?,
    subtitleMode: SubtitlePlaybackMode?,
    subtitleLang: String?,
): ServerRepository {
    val mocked = mockk<ServerRepository>()
    every { mocked.currentUserDto } returns
        ServerUserConfig(
            id = UUID.randomUUID(),
            configuration =
                DefaultUserConfiguration.copy(
                    audioLanguagePreference = audioLang,
                    subtitleMode = subtitleMode ?: SubtitlePlaybackMode.DEFAULT,
                    subtitleLanguagePreference = subtitleLang,
                ),
        )

    return mocked
}

private fun runTest(input: TestInput) {
    val service =
        StreamChoiceService(
            mockServerRepo(input.userAudioLang, input.userSubtitleMode, input.userSubtitleLang),
            mockk<SeriesTrackChoiceDao>(),
        )
    val appPreferences =
        AppPreferences.getDefaultInstance().updatePlaybackPreferences {
            subtitlePreferredKeywords = input.preferredKeywords
            subtitleAvoidedKeywords = input.avoidedKeywords
        }
    val result =
        service.chooseSubtitleStream(
            audioStreamLang = input.streamAudioLang,
            candidates = input.subtitles,
            itemPlayback = input.itemPlayback,
            stc = input.plc,
            prefs =
                UserPreferences(
                    appPreferences,
                    JellyfinUserPreferences(
                        preferredAudioLanguage = input.appAudioLang,
                        preferredSubtitleLanguage = input.appSubtitleLang,
                        subtitleMode = input.appSubtitleMode,
                    ),
                ),
        )
    Assert.assertEquals(input.expectedIndex, result.stream?.index)
}

fun subtitle(
    index: Int,
    lang: String?,
    default: Boolean = false,
    forced: Boolean = false,
    sdh: Boolean = false,
    external: Boolean = false,
    title: String? = null,
    hearingImpaired: Boolean = false,
    displayTitle: String? = null,
): MediaStream =
    MediaStream(
        type = MediaStreamType.SUBTITLE,
        language = lang,
        isDefault = default,
        isForced = forced,
        isHearingImpaired = sdh || hearingImpaired,
        displayTitle = displayTitle,
        isInterlaced = false,
        index = index,
        isExternal = external,
        isTextSubtitleStream = true,
        supportsExternalStream = true,
        title = title,
        isOriginal = true,
    )

fun audio(
    index: Int,
    lang: String?,
    default: Boolean = false,
    title: String? = null,
): MediaStream =
    MediaStream(
        type = MediaStreamType.AUDIO,
        language = lang,
        isDefault = default,
        isForced = false,
        isHearingImpaired = false,
        isInterlaced = false,
        index = index,
        isExternal = false,
        isTextSubtitleStream = true,
        supportsExternalStream = true,
        title = title,
        isOriginal = true,
    )

private fun itemPlayback(
    audioIndex: Int = TrackIndex.UNSPECIFIED,
    subtitleIndex: Int = TrackIndex.UNSPECIFIED,
): ItemPlayback =
    ItemPlayback(
        rowId = 1,
        userId = 1,
        itemId = UUID.randomUUID(),
        sourceId = UUID.randomUUID(),
        audioIndex = audioIndex,
        subtitleIndex = subtitleIndex,
    )

private fun plc(
    audioLang: String? = null,
    subtitleLang: String? = null,
    subtitlesDisabled: Boolean? = if (subtitleLang != null) false else null,
    subtitlesOnlyForced: Boolean? = if (subtitleLang != null) false else null,
): List<SeriesTrackChoice> =
    buildList {
        audioLang
            ?.let {
                SeriesTrackChoice(
                    userId = 1,
                    language = audioLang,
                    parentId = UUID.randomUUID(),
                    type = SeriesTrackChoiceType.AUDIO,
                    activation = ActivationFlag.ACTIVATED,
                    trackFlags = 0,
                    codec = null,
                    relativeTrackIndex = null,
                    title = null,
                    audioChannels = null,
                )
            }?.let(::add)

        if (subtitleLang != null) {
            SeriesTrackChoice(
                userId = 1,
                language = subtitleLang,
                parentId = UUID.randomUUID(),
                type = SeriesTrackChoiceType.SUBTITLE,
                activation = ActivationFlag.ACTIVATED,
                trackFlags = 0,
                codec = null,
                relativeTrackIndex = null,
                title = null,
                audioChannels = null,
            ).let(::add)
        } else if (subtitlesDisabled == true) {
            SeriesTrackChoice(
                userId = 1,
                language = null,
                parentId = UUID.randomUUID(),
                type = SeriesTrackChoiceType.SUBTITLE,
                activation = ActivationFlag.DISABLED,
                trackFlags = 0,
                codec = null,
                relativeTrackIndex = null,
                title = null,
                audioChannels = null,
            ).let(::add)
        } else if (subtitlesOnlyForced == true) {
            SeriesTrackChoice(
                userId = 1,
                language = null,
                parentId = UUID.randomUUID(),
                type = SeriesTrackChoiceType.SUBTITLE,
                activation = ActivationFlag.ONLY_FORCED,
                trackFlags = 0,
                codec = null,
                relativeTrackIndex = null,
                title = null,
                audioChannels = null,
            ).let(::add)
        }
    }

/** Fork: a subtitle track the user picked by hand for a series, remembered with its title and flags */
private fun pickedSubtitle(
    title: String,
    relativeIndex: Int,
    vararg flags: TrackFlag,
): List<SeriesTrackChoice> =
    listOf(
        SeriesTrackChoice(
            userId = 1,
            language = "eng",
            parentId = UUID.randomUUID(),
            type = SeriesTrackChoiceType.SUBTITLE,
            activation = ActivationFlag.ACTIVATED,
            trackFlags = flags.fold(0) { acc, f -> acc or f.flag },
            codec = null,
            relativeTrackIndex = relativeIndex,
            title = title,
            audioChannels = null,
        ),
    )

class KeywordMatchingTest {
    @Test
    fun `keywords match at the start of a word`() {
        Assert.assertTrue(StreamChoiceService.titleMatches("English - Default - ASS", listOf("eng")))
        Assert.assertTrue(StreamChoiceService.titleMatches("[eng] Full", listOf("eng")))
        Assert.assertTrue(StreamChoiceService.titleMatches("Dubtitle (SDH)", listOf("dub")))
        Assert.assertTrue(StreamChoiceService.titleMatches("Signs/Songs", listOf("songs")))
        Assert.assertTrue(StreamChoiceService.titleMatches("English - SUBRIP - External", listOf("ext")))
        Assert.assertFalse(StreamChoiceService.titleMatches("Bengali", listOf("eng")))
        Assert.assertFalse(StreamChoiceService.titleMatches("English [CEB Restyled]", listOf("styled")))
    }

    @Test
    fun `group tags can be left out`() {
        Assert.assertEquals("Full Subtitles  ", StreamChoiceService.withoutTags("Full Subtitles [Official+Signs/Songs]"))
        Assert.assertEquals("[Signs]", StreamChoiceService.withoutTags("[Signs]"))
        Assert.assertEquals("Forced (Signs only)", StreamChoiceService.withoutTags("Forced (Signs only)"))
    }

    @Test
    fun `a tag that is one avoided word counts, a group tag doesn't`() {
        val avoided = listOf("signs", "songs", "forced", "foreign", "dub", "commentary", "ext")
        Assert.assertTrue(StreamChoiceService.avoids("English [Forced]", false, avoided))
        Assert.assertTrue(StreamChoiceService.avoids("English [ forced ]", false, avoided))
        Assert.assertTrue(StreamChoiceService.avoids("English", true, avoided))
        Assert.assertTrue(StreamChoiceService.avoids(null, true, avoided))
        Assert.assertTrue(StreamChoiceService.avoids("Signs & Songs", false, avoided))
        Assert.assertFalse(StreamChoiceService.avoids("Full Subtitles [Official+Signs/Songs]", false, avoided))
        Assert.assertFalse(StreamChoiceService.avoids("English [SDH]", false, avoided))
        Assert.assertFalse(StreamChoiceService.avoids("English", false, avoided))
        Assert.assertFalse(StreamChoiceService.avoids("English", true, listOf("signs")))
    }
}
