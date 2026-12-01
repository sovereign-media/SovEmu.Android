package media.sovereign.sovemu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import media.sovereign.sovemu.core.AccountText
import media.sovereign.sovemu.core.LaunchText
import media.sovereign.sovemu.core.ProfileFacts

// The TV's Account screen, after Sovereign's ten-foot Account (layout B): the identity column on
// the left (avatar, name, role, the account's buttons), and beside it one panel, the facts on
// Profile and the settings on Settings. Sizes are the ten-foot spec's at this app's 1280 dp
// canvas (two thirds of its 1920 px).

/** Keys in the screen's [FocusMemory]: Back from what a control opened lands on it. */
private fun tabKey(tab: AccountTab) = "account:tab:${tab.name}"
private const val CHANGE_USER = "account:change-user"
private const val SIGN_OUT = "account:sign-out"
private const val MUSIC = "account:music"
private const val SCREENSAVER = "account:screensaver"
private const val CONTROLLERS = "account:controllers"
private const val DISPLAY_FILTERS = "account:display-filters"

/** Which control of a group last had the focus: read only when a key is pressed. */
private class LastFocused {
    var requester: FocusRequester? = null
}

/** [requester], noted in [last] whenever it takes the focus. */
private fun Modifier.notes(requester: FocusRequester, last: LastFocused): Modifier =
    focusRequester(requester).onFocusChanged { if (it.isFocused) last.requester = requester }

/**
 * The Account screen: *Account* on the wordmark's line with its *Profile* and *Settings* tabs,
 * the identity column, and the selected tab's panel. The tab and the focus are kept with the
 * screen, so Back from *Controllers* or *Display filters* lands on the row that opened it.
 *
 * The D-pad: Down from the tabs enters the panel's side (the first identity button on Profile,
 * whose panel only reads; the first setting on Settings); Up from the top of either column goes
 * to the selected tab, never the nearest; Right from an identity button reaches the settings,
 * and Left from a setting returns to the identity button it left. Left from the identity column
 * goes to the dock.
 */
@Composable
fun AccountScreen(profile: ProfileFacts, uptime: String, nav: Nav, modifier: Modifier = Modifier) {
    var tab by rememberSaveable { mutableStateOf(AccountTab.Profile) }
    val memory = rememberFocusMemory()
    val dock = LocalDockFocus.current
    val selectedTab = remember { FocusRequester() }
    val changeUser = remember { FocusRequester() }
    val signOut = remember { FocusRequester() }
    val firstSetting = remember { FocusRequester() }
    val lastIdentity = remember { LastFocused() }
    val lastSetting = remember { LastFocused() }
    // Right from the identity column: the settings, where it left them, on Settings only.
    val toSettings = { lastSetting.requester ?: firstSetting }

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
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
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
        Row(Modifier.fillMaxSize().padding(top = 24.dp, bottom = 24.dp)) {
            IdentityColumn(
                profile,
                Modifier.width(304.dp),
            ) {
                IdentityButton(
                    LaunchText.CHANGE_USER_OR_SERVER,
                    Lucide.ArrowLeftRight,
                    onClick = nav.accounts,
                    modifier = Modifier
                        .focusProperties {
                            up = selectedTab
                            if (dock != null) left = dock
                            right = if (tab == AccountTab.Settings) {
                                toSettings()
                            } else {
                                FocusRequester.Cancel
                            }
                        }
                        .notes(changeUser, lastIdentity)
                        .remembersFocus(memory, CHANGE_USER),
                )
                IdentityButton(
                    AccountText.SIGN_OUT,
                    Lucide.LogOut,
                    onClick = nav.signOut,
                    danger = true,
                    modifier = Modifier
                        .focusProperties {
                            down = FocusRequester.Cancel
                            if (dock != null) left = dock
                            right = if (tab == AccountTab.Settings) {
                                toSettings()
                            } else {
                                FocusRequester.Cancel
                            }
                        }
                        .notes(signOut, lastIdentity)
                        .remembersFocus(memory, SIGN_OUT),
                )
            }
            Spacer(Modifier.width(32.dp))
            val panel = Modifier.weight(1f).widthIn(max = 760.dp)
            when (tab) {
                AccountTab.Profile -> FactsPanel(profile, uptime, panel)

                AccountTab.Settings -> SettingsPanel(panel) {
                    val settingLeft = Modifier.focusProperties {
                        left = lastIdentity.requester ?: changeUser
                        right = FocusRequester.Cancel
                    }
                    SettingRow(
                        Lucide.Music,
                        AccountText.MUSIC,
                        AccountText.MUSIC_HINT,
                        onClick = nav.toggleMusic,
                        modifier = settingLeft
                            .focusProperties { up = selectedTab }
                            .notes(firstSetting, lastSetting)
                            .remembersFocus(memory, MUSIC),
                    ) { Switch(nav.music()) }
                    SettingRow(
                        Lucide.Play,
                        AccountText.SCREENSAVER,
                        AccountText.SCREENSAVER_HINT,
                        onClick = nav.nextScreensaver,
                        modifier = settingLeft
                            .notes(remember { FocusRequester() }, lastSetting)
                            .remembersFocus(memory, SCREENSAVER),
                    ) { ValueChip(AccountText.screensaver(nav.screensaver())) }
                    SettingRow(
                        Lucide.Gamepad2,
                        AccountText.CONTROLLERS,
                        AccountText.CONTROLLERS_HINT,
                        onClick = nav.controllers,
                        modifier = settingLeft
                            .notes(remember { FocusRequester() }, lastSetting)
                            .remembersFocus(memory, CONTROLLERS),
                    ) { Chevron() }
                    SettingRow(
                        Lucide.Monitor,
                        AccountText.DISPLAY_FILTERS,
                        AccountText.DISPLAY_FILTERS_HINT,
                        onClick = nav.displayFilters,
                        modifier = settingLeft
                            .focusProperties { down = FocusRequester.Cancel }
                            .notes(remember { FocusRequester() }, lastSetting)
                            .remembersFocus(memory, DISPLAY_FILTERS),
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
        modifier.padding(top = 24.dp),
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
            .clip(CircleShape)
            .background(if (focused) Color.White.copy(alpha = 0.1f) else Color.Transparent)
            .border(
                if (focused) 2.dp else 1.dp,
                when {
                    focused -> Color.White.copy(alpha = 0.6f)
                    danger -> Sov.Red700
                    else -> Color.White.copy(alpha = 0.15f)
                },
                CircleShape,
            )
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

/** A panel in the dock's language: its fill and edge, rounded. */
private fun Modifier.panel(): Modifier = clip(RoundedCornerShape(28.dp))
    .background(Sov.Surface.copy(alpha = 0.9f))
    .border(2.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(28.dp))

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
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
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
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(shape)
            .background(if (focused) Color.White.copy(alpha = 0.1f) else Color.Transparent)
            .borderIf(focused, 2.dp, Color.White.copy(alpha = 0.6f), shape)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LucideIcon(icon, tint = if (focused) Color.White else Sov.Slate400, size = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                hint,
                color = Sov.Slate400,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        control()
    }
}

/** An on/off switch's look (the row is what is pressed). */
@Composable
private fun Switch(on: Boolean) = Box(
    Modifier
        .width(44.dp)
        .height(24.dp)
        .clip(CircleShape)
        .background(if (on) Sov.Accent else Sov.Edge)
        .padding(3.dp),
    contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
) {
    Box(Modifier.size(18.dp).clip(CircleShape).background(Color.White))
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
        .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
        .padding(horizontal = 14.dp, vertical = 6.dp),
)

@Composable
private fun Chevron() = LucideIcon(Lucide.ChevronRight, tint = Sov.Slate400, size = 20.dp)
