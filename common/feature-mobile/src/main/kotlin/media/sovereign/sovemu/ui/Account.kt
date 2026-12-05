package media.sovereign.sovemu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import media.sovereign.sovemu.core.AccountText
import media.sovereign.sovemu.core.LaunchText
import media.sovereign.sovemu.core.MusicVolume
import media.sovereign.sovemu.core.ProfileFacts
import media.sovereign.sovemu.core.TvSignIn

/** The column's width on a tablet: a readable column, not cards stretched across the screen. */
private val READABLE = 560.dp

/**
 * The phone and tablet Account screen, after Sovereign's phone Account: *Account*, a tab row
 * (*Profile*, *Settings*), and a centred column of cards. Profile: who is signed in, with *Sign
 * in a TV*, *Change user or server* and *Sign out*, then the account's facts and this device's.
 * Settings: the app's own settings (music, controllers, display filters).
 */
@Composable
fun AccountScreen(profile: ProfileFacts, uptime: String, nav: Nav, modifier: Modifier = Modifier) {
    var tab by rememberSaveable { mutableStateOf(AccountTab.Profile) }
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        val brandLine = LocalBrandLine.current
        Text(
            AccountText.TITLE,
            color = Color.White,
            style = SovType.ScreenTitleCompact,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).then(
                brandLine?.let { Modifier.onBrandLine(it, leading = 16.dp) }
                    ?: Modifier.statusBarsPadding().padding(top = 16.dp),
            ),
        )
        PrimaryTabRow(
            selectedTabIndex = tab.ordinal,
            containerColor = Color.Transparent,
            contentColor = Color.White,
            modifier = Modifier.widthIn(max = READABLE).padding(top = 8.dp),
        ) {
            for (t in AccountTab.entries) {
                Tab(
                    selected = t == tab,
                    onClick = { tab = t },
                    text = {
                        Text(
                            t.label,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (t == tab) Color.White else Sov.Slate400,
                        )
                    },
                )
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = READABLE).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    AccountTab.Profile -> {
                        IdentityCard(profile, nav)
                        Card("Account") {
                            FactRow("Member since", profile.memberSince)
                            FactRow("Games played", profile.gamesPlayed)
                            FactRow("Last played", profile.lastPlayed)
                            FactRow("Saves", profile.saves)
                        }
                        Card("This device") {
                            FactRow("Device", profile.device)
                            FactRow("App version", profile.appVersion)
                            FactRow("Server", profile.server)
                            FactRow("Server version", profile.serverVersion)
                            FactRow("Server uptime", uptime)
                        }
                    }

                    AccountTab.Settings -> Card(AccountText.SETTINGS) {
                        SettingRow(
                            Lucide.Music,
                            AccountText.MUSIC,
                            AccountText.MUSIC_HINT,
                            nav.toggleMusic,
                        ) {
                            Switch(
                                checked = nav.music(),
                                onCheckedChange = { nav.toggleMusic() },
                                colors = SwitchDefaults.colors(checkedTrackColor = Sov.Accent),
                            )
                        }
                        if (nav.music()) VolumeRow(nav.musicVolume(), nav.setMusicVolume)
                        SettingRow(
                            Lucide.Gamepad2,
                            AccountText.CONTROLLERS,
                            AccountText.CONTROLLERS_HINT,
                            nav.controllers,
                        ) { Chevron() }
                        SettingRow(
                            Lucide.Monitor,
                            AccountText.DISPLAY_FILTERS,
                            AccountText.DISPLAY_FILTERS_HINT,
                            nav.displayFilters,
                        ) { Chevron() }
                        SettingRow(
                            Lucide.Gauge,
                            AccountText.CONNECTION_TEST,
                            AccountText.CONNECTION_TEST_HINT,
                            nav.connectionTest,
                        ) { Chevron() }
                    }
                }
            }
        }
    }
}

/** A card: the panel colour and edge, with an optional [title]. */
@Composable
private fun Card(title: String?, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(16.dp))
        .background(Sov.Panel.copy(alpha = 0.8f))
        .border(1.dp, Sov.Edge, RoundedCornerShape(16.dp))
        .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    if (title != null) {
        Text(title, color = Color.White, style = SovType.PanelTitle)
    }
    content()
}

/** Who is signed in, centred: the initials, the name, the role, and the account's buttons. */
@Composable
private fun IdentityCard(profile: ProfileFacts, nav: Nav) = Card(null) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val name = profile.username
        Box(
            Modifier.size(88.dp).clip(CircleShape).background(Sov.Accent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name?.let(::initials) ?: "",
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            name ?: AccountText.LOADING,
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 12.dp),
        )
        profile.role?.let { role ->
            Text(
                role,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .clip(CircleShape)
                    .background(
                        if (role == AccountText.role(admin = true)) Sov.Accent else Sov.Edge,
                    )
                    .padding(horizontal = 12.dp, vertical = 3.dp),
            )
        }
    }
    Column(
        Modifier.padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CardButton(TvSignIn.TITLE, Lucide.Tv, nav.signInTv)
        CardButton(LaunchText.CHANGE_USER_OR_SERVER, Lucide.ArrowLeftRight, nav.accounts)
        CardButton(AccountText.SIGN_OUT, Lucide.LogOut, nav.signOut, danger = true)
    }
}

/** A full-width outlined button; [danger] is *Sign out*, the one red control. */
@Composable
private fun CardButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    danger: Boolean = false,
) = Row(
    Modifier
        .fillMaxWidth()
        .height(44.dp)
        .clip(RoundedCornerShape(6.dp))
        .border(1.dp, if (danger) Sov.Red700 else Sov.Edge, RoundedCornerShape(6.dp))
        .clickable(onClick = onClick),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
) {
    LucideIcon(icon, tint = if (danger) Sov.Red400 else Sov.Slate300, size = 20.dp)
    Text(label, color = Color.White, style = SovType.RowLabel)
}

/** A fact: its label on the left, muted, and its value right-aligned, wrapping if it must. */
@Composable
private fun FactRow(label: String, value: String) = Row(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    Text(label, color = Sov.Slate400, fontSize = 14.sp)
    Text(
        value,
        color = Sov.Slate100,
        fontSize = 14.sp,
        textAlign = TextAlign.End,
        modifier = Modifier.weight(1f),
    )
}

/** A setting: its glyph, its label over a hint, and [control] on the right; the row presses. */
@Composable
private fun SettingRow(
    icon: ImageVector,
    label: String,
    hint: String,
    onClick: () -> Unit,
    control: @Composable () -> Unit,
) = Row(
    Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(10.dp))
        .clickable(onClick = onClick)
        .padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    LucideIcon(icon, tint = Sov.Slate400, size = 20.dp)
    Column(Modifier.weight(1f)) {
        Text(label, color = Color.White, style = SovType.RowLabel)
        Text(hint, color = Sov.Slate400, style = SovType.RowHint)
    }
    control()
}

/** The music's volume, under its switch while music is on: a slider in 5% steps, and the value. */
@Composable
private fun VolumeRow(volume: Float, onChange: (Float) -> Unit) = Column(
    Modifier.fillMaxWidth().padding(vertical = 8.dp),
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LucideIcon(Lucide.Volume2, tint = Sov.Slate400, size = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(AccountText.MUSIC_VOLUME, color = Color.White, style = SovType.RowLabel)
            Text(AccountText.MUSIC_VOLUME_HINT, color = Sov.Slate400, style = SovType.RowHint)
        }
        Text(MusicVolume.label(volume), color = Sov.Slate200, style = SovType.RowLabel)
    }
    Slider(
        value = volume,
        onValueChange = { onChange(MusicVolume.step(it, 0)) },
        valueRange = 0f..1f,
        steps = (1 / MusicVolume.STEP).roundToInt() - 1,
        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Sov.Accent),
        modifier = Modifier
            .padding(start = 32.dp)
            .semantics { contentDescription = AccountText.MUSIC_VOLUME },
    )
}

/** A setting's value, in a quiet pill: pressing the row moves it on. */
@Composable
private fun ValueChip(value: String) = Text(
    value,
    color = Sov.Slate200,
    fontSize = 14.sp,
    fontWeight = FontWeight.Medium,
    modifier = Modifier
        .clip(CircleShape)
        .border(1.dp, Sov.Hairline, CircleShape)
        .padding(horizontal = 14.dp, vertical = 6.dp),
)

@Composable
private fun Chevron() = LucideIcon(Lucide.ChevronRight, tint = Sov.Slate400, size = 20.dp)
