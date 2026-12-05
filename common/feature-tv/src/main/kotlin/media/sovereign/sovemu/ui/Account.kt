package media.sovereign.sovemu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import media.sovereign.sovemu.core.AccountText
import media.sovereign.sovemu.core.LaunchText
import media.sovereign.sovemu.core.MusicVolume
import media.sovereign.sovemu.core.ProfileFacts

// The TV's Account screen, after Sovereign's ten-foot Account (layout B): on Profile, the identity
// column on the left (avatar, name, role, the account's buttons) and the facts beside it; on
// Settings, the settings panel alone. Either is centred in the space under the header. Sizes are
// the ten-foot spec's at this app's 1280 dp canvas (two thirds of its 1920 px).

/** Keys in the screen's [FocusMemory]: Back from what a control opened lands on it. */
private fun tabKey(tab: AccountTab) = "account:tab:${tab.name}"
private const val CHANGE_USER = "account:change-user"
private const val SIGN_OUT = "account:sign-out"
private const val MUSIC = "account:music"
private const val MUSIC_VOLUME = "account:music-volume"
private const val CONTROLLERS = "account:controllers"
private const val DISPLAY_FILTERS = "account:display-filters"
private const val CONNECTION_TEST = "account:connection-test"

/** The facts panel's widest, beside the identity column. */
private val FACTS_WIDTH = 760.dp

/** The settings panel's width, standing alone: a little narrower than the facts, for reading. */
private val SETTINGS_WIDTH = 640.dp

/**
 * The Account screen: *Account* on the wordmark's line with its *Profile* and *Settings* tabs,
 * then the selected tab's content, centred under them: the identity column and the facts on
 * Profile, the settings panel alone on Settings. The tab and the focus are kept with the screen,
 * so Back from *Controllers*, *Display filters* or *Connection test* lands on the row that opened
 * it.
 *
 * The D-pad: Down from the tabs enters the pane (the first identity button on Profile, whose
 * facts only read; the first setting on Settings); Up from the top of the pane goes to the
 * selected tab, never the nearest. Left from the pane's left edge (an identity button, or a
 * setting) goes to the dock; Right from it stays, as nothing to its right takes the focus.
 */
@Composable
fun AccountScreen(profile: ProfileFacts, uptime: String, nav: Nav, modifier: Modifier = Modifier) {
    var tab by rememberSaveable { mutableStateOf(AccountTab.Profile) }
    val memory = rememberFocusMemory()
    val dock = LocalDockFocus.current
    val selectedTab = remember { FocusRequester() }
    val changeUser = remember { FocusRequester() }
    val firstSetting = remember { FocusRequester() }
    // The pane's left edge: Left goes to the dock (stays without one); Right finds nothing.
    val edge = Modifier.focusProperties {
        left = dock ?: FocusRequester.Cancel
        right = FocusRequester.Cancel
    }

    Column(modifier.fillMaxSize().padding(horizontal = 32.dp)) {
        val brandLine = LocalBrandLine.current
        Row(
            brandLine?.let { Modifier.onBrandLine(it, leading = 32.dp) }
                ?: Modifier.statusBarsPadding().padding(top = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(
                AccountText.TITLE,
                color = Color.White,
                style = SovType.ScreenTitle,
            )
            ChipStrip {
                for (t in AccountTab.entries) {
                    val selected = t == tab
                    Chip(
                        t.label,
                        if (t ==
                            AccountTab.Profile
                        ) {
                            Lucide.CircleUser
                        } else {
                            Lucide.SlidersHorizontal
                        },
                        onClick = { tab = t },
                        on = selected,
                        modifier = Modifier
                            .then(if (selected) Modifier.focusRequester(selectedTab) else Modifier)
                            .focusProperties {
                                down = if (tab == AccountTab.Profile) changeUser else firstSetting
                                if (t == AccountTab.entries.first() && dock != null) left = dock
                                if (t == AccountTab.entries.last()) right = FocusRequester.Cancel
                            }
                            .remembersFocus(memory, tabKey(t), initial = selected),
                    )
                }
            }
        }
        Box(
            Modifier.fillMaxSize().padding(vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (tab) {
                AccountTab.Profile -> Row(verticalAlignment = Alignment.CenterVertically) {
                    IdentityColumn(profile, Modifier.width(304.dp)) {
                        IdentityButton(
                            LaunchText.CHANGE_USER_OR_SERVER,
                            Lucide.ArrowLeftRight,
                            onClick = nav.accounts,
                            modifier = edge
                                .focusProperties { up = selectedTab }
                                .focusRequester(changeUser)
                                .remembersFocus(memory, CHANGE_USER),
                        )
                        IdentityButton(
                            AccountText.SIGN_OUT,
                            Lucide.LogOut,
                            onClick = nav.signOut,
                            danger = true,
                            modifier = edge
                                .focusProperties { down = FocusRequester.Cancel }
                                .remembersFocus(memory, SIGN_OUT),
                        )
                    }
                    Spacer(Modifier.width(32.dp))
                    FactsPanel(
                        profile,
                        uptime,
                        Modifier.weight(1f, fill = false).widthIn(max = FACTS_WIDTH),
                    )
                }

                AccountTab.Settings -> SettingsPanel(Modifier.width(SETTINGS_WIDTH)) {
                    SettingRow(
                        Lucide.Music,
                        AccountText.MUSIC,
                        AccountText.MUSIC_HINT,
                        onClick = nav.toggleMusic,
                        modifier = edge
                            .focusProperties { up = selectedTab }
                            .focusRequester(firstSetting)
                            .remembersFocus(memory, MUSIC),
                    ) { SovSwitch(nav.music()) }
                    if (nav.music()) {
                        VolumeRow(
                            nav.musicVolume(),
                            nav.setMusicVolume,
                            modifier = edge.remembersFocus(memory, MUSIC_VOLUME),
                        )
                    }
                    SettingRow(
                        Lucide.Gamepad2,
                        AccountText.CONTROLLERS,
                        AccountText.CONTROLLERS_HINT,
                        onClick = nav.controllers,
                        modifier = edge.remembersFocus(memory, CONTROLLERS),
                    ) { Chevron() }
                    SettingRow(
                        Lucide.Monitor,
                        AccountText.DISPLAY_FILTERS,
                        AccountText.DISPLAY_FILTERS_HINT,
                        onClick = nav.displayFilters,
                        modifier = edge.remembersFocus(memory, DISPLAY_FILTERS),
                    ) { Chevron() }
                    SettingRow(
                        Lucide.Gauge,
                        AccountText.CONNECTION_TEST,
                        AccountText.CONNECTION_TEST_HINT,
                        onClick = nav.connectionTest,
                        modifier = edge
                            .focusProperties { down = FocusRequester.Cancel }
                            .remembersFocus(memory, CONNECTION_TEST),
                    ) { Chevron() }
                }
            }
        }
    }
}

/**
 * Who is signed in, with no card: the initials in a ringed disc, the name, the role pill, then
 * [buttons], stacked.
 */
@Composable
private fun IdentityColumn(
    profile: ProfileFacts,
    modifier: Modifier = Modifier,
    buttons: @Composable () -> Unit,
) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val name = profile.username
        Box(
            Modifier.size(136.dp).border(4.dp, Sov.Accent, CircleShape).padding(8.dp)
                .clip(CircleShape).background(Sov.Accent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name?.let(::initials) ?: "",
                color = Color.White,
                fontSize = 44.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            name ?: AccountText.LOADING,
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 20.dp),
        )
        profile.role?.let { RolePill(it, Modifier.padding(top = 12.dp)) }
        Column(
            Modifier.padding(top = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { buttons() }
    }
}

@Composable
private fun RolePill(role: String, modifier: Modifier = Modifier) = Text(
    role,
    color = Color.White,
    fontSize = 14.sp,
    fontWeight = FontWeight.SemiBold,
    modifier = modifier
        .clip(CircleShape)
        .background(if (role == AccountText.role(admin = true)) Sov.Accent else Sov.Edge)
        .padding(horizontal = 14.dp, vertical = 4.dp),
)

/**
 * An identity button: a 240 × 40 pill, its glyph before its label, outlined at rest and the
 * dock's focus when focused. [danger] is *Sign out*, the one red control.
 */
@Composable
private fun IdentityButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Row(
        modifier
            .width(240.dp)
            .height(40.dp)
            .focusHalo({ focused }, 20.dp)
            .clip(CircleShape)
            .background(if (focused) Sov.FocusFill else Color.Transparent)
            .border(1.dp, if (danger) Sov.Red700 else Sov.Hairline, CircleShape)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        LucideIcon(
            icon,
            tint = when {
                danger -> Sov.Red400
                focused -> Color.White
                else -> Sov.Slate400
            },
            size = 20.dp,
        )
        Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The panels' corner, the dock's. */
private val PanelShape = RoundedCornerShape(24.dp)

/**
 * A panel in the dock's language: its fill and edge, rounded. One shape for the clip and the
 * edge: a tighter edge inside a rounder clip is cut away mid-corner.
 */
private fun Modifier.panel(): Modifier = clip(PanelShape)
    .background(Sov.Glass)
    .border(1.dp, Sov.Hairline, PanelShape)

/** The Profile tab's panel: Account and This device, rows read but never focused. */
@Composable
private fun FactsPanel(profile: ProfileFacts, uptime: String, modifier: Modifier = Modifier) {
    Column(modifier.panel().padding(horizontal = 20.dp, vertical = 12.dp)) {
        FactsHeading("Account")
        FactRow(Lucide.CalendarDays, "Member since", profile.memberSince)
        FactRow(Lucide.Gamepad2, "Games played", profile.gamesPlayed)
        FactRow(Lucide.History, "Last played", profile.lastPlayed)
        FactRow(Lucide.Save, "Saves", profile.saves)
        Box(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().height(1.dp)
                .background(Sov.Edge),
        )
        FactsHeading("This device")
        FactRow(Lucide.Tv, "Device", profile.device)
        FactRow(Lucide.Info, "App version", profile.appVersion)
        FactRow(Lucide.Globe, "Server", profile.server)
        FactRow(Lucide.Server, "Server version", profile.serverVersion)
        FactRow(Lucide.Timer, "Server uptime", uptime)
    }
}

@Composable
private fun FactsHeading(text: String) = Box(
    Modifier.fillMaxWidth().height(32.dp).padding(start = 12.dp),
    contentAlignment = Alignment.CenterStart,
) {
    Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
}

/** A fact: its glyph and label on the left, the value right-aligned, cut short if it must be. */
@Composable
private fun FactRow(icon: ImageVector, label: String, value: String) = Row(
    Modifier.fillMaxWidth().height(40.dp).padding(start = 12.dp, end = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    LucideIcon(icon, tint = Sov.Slate400, size = 20.dp)
    Text(
        label,
        color = Sov.Slate300,
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier.padding(start = 12.dp, end = 16.dp),
    )
    Text(
        value,
        color = Color.White,
        fontSize = 16.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.End,
        modifier = Modifier.weight(1f),
    )
}

/** The Settings tab's panel: its heading, then [rows]. */
@Composable
private fun SettingsPanel(modifier: Modifier = Modifier, rows: @Composable () -> Unit) {
    Column(modifier.panel().padding(horizontal = 12.dp, vertical = 12.dp)) {
        Row(
            Modifier.padding(start = 12.dp, top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LucideIcon(Lucide.SlidersHorizontal, size = 20.dp)
            Text(
                AccountText.SETTINGS,
                color = Color.White,
                style = SovType.PanelTitle,
            )
        }
        Box(
            Modifier.padding(horizontal = 8.dp).fillMaxWidth().height(1.dp).background(Sov.Edge),
        )
        Column(
            Modifier.padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) { rows() }
    }
}

/**
 * A setting: its glyph, its label over a one-line hint, and [control] on the right. The whole
 * row takes the focus and A; the control only shows the value.
 */
@Composable
private fun SettingRow(
    icon: ImageVector,
    label: String,
    hint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    control: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .focusHalo({ focused }, 10.dp)
            .clip(shape)
            .background(if (focused) Sov.FocusFill else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LucideIcon(icon, tint = if (focused) Color.White else Sov.Slate400, size = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(label, color = Color.White, style = SovType.RowLabel)
            Text(
                hint,
                color = Sov.Slate400,
                style = SovType.RowHint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        control()
    }
}

/**
 * The music's volume, under its switch while music is on: left and right on the remote move it
 * in 5% steps, shown as a bar and the percentage. The row keeps the focus while they do; up and
 * down leave it as from any other row.
 */
@Composable
private fun VolumeRow(volume: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    val label = MusicVolume.label(volume)
    Row(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .focusHalo({ focused }, 10.dp)
            .clip(shape)
            .background(if (focused) Sov.FocusFill else Color.Transparent)
            .onPreviewKeyEvent { event ->
                val steps = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) onChange(MusicVolume.step(volume, steps))
                true
            }
            .semantics(mergeDescendants = true) {
                contentDescription = AccountText.MUSIC_VOLUME
                stateDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(volume, 0f..1f)
                setProgress {
                    onChange(MusicVolume.step(it, 0))
                    true
                }
            }
            .focusable(interactionSource = source)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LucideIcon(Lucide.Volume2, tint = if (focused) Color.White else Sov.Slate400, size = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(AccountText.MUSIC_VOLUME, color = Color.White, style = SovType.RowLabel)
            Text(
                AccountText.MUSIC_VOLUME_HINT,
                color = Sov.Slate400,
                style = SovType.RowHint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.width(160.dp).height(6.dp).clip(CircleShape).background(Sov.Hairline)) {
            Box(
                Modifier
                    .fillMaxWidth(volume)
                    .height(6.dp)
                    .background(if (focused) Color.White else Sov.Accent),
            )
        }
        Text(
            label,
            color = Sov.Slate200,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(48.dp),
        )
    }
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
