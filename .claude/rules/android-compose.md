---
paths:
  - "common/*/src/main/**/*.kt"
  - "apps/*/src/main/**/*.kt"
---

# SovEmu.Android: Compose

Rules from the official Compose guidance (tags point at the sources at the end), with a few
learned in Sovereign.Android; "(judgement)" marks ours. Dependency injection is Hilt, as
Sovereign.Android's (see android-kotlin.md), and screens get their state from Hilt ViewModels, as
Sovereign's do: one per Navigation 3 entry (`hiltViewModel()`, the entry decorators
`rememberSaveableStateHolderNavEntryDecorator` and `rememberViewModelStoreNavEntryDecorator`),
cleared when it is popped. A page stack made afresh (the account screens, each account's app)
keeps its ViewModels in its own store (`rememberViewModelStoreOwner`), cleared when it goes. The
account screens have theirs (`LaunchViewModels.kt`), and so do Home, a system's games, Search,
*Sign in a TV* (`LibraryViewModels.kt`) and the player (`PlayerViewModel`: the session, the
menu's calls; the screen keeps only what needs its window, the stream and the video view).

## Naming and shape

- Composables that emit UI are PascalCase nouns (`CoverCard`, not `RenderCover`); composables that
  return a value are camelCase; factories of remembered objects start with `remember`. A
  composable either emits UI or returns a value, never both. [API][KS]
- **Every public composable that emits UI takes one `modifier: Modifier = Modifier`**, the first
  optional parameter, applied once, first in the chain, on the root. Order: required parameters,
  `modifier`, optional parameters, then a trailing `content` slot. Prefer slots over
  `String`/icon parameters where callers vary the content. [API][CAPI]
- Don't add parameters for what a modifier already does (click, clip, padding). [CAPI]
- Stateless by default: a value plus an `onXChange` callback; never take `MutableState<T>` or
  `State<T>` parameters (take a value or `() -> T`). [API][CAPI]
- One component, one job; behaviour that fits any element is a modifier. [CAPI]

## State and data flow

- Unidirectional data flow: `Store` and a screen's remembered state produce state and handle
  events; composables render it and forward events. [UI][HOIST]
- **Only a ViewModel (or, until its screen has one, the screen-level composable) touches `Store`,
  `SovEmuApi` or `Controller`**; composables get plain values and lambdas. A ViewModel is thin:
  it wires the API to the plain `:common:core` class that holds the logic (`LoginViewModel` owns
  a `SignInFlow`), so the logic stays tested on the JVM. A component's state and calls live in a plain class in `core` behind a
  small service interface `SovEmuApi` implements, created by the screen and tested on the JVM
  with a fake (`CheatsModel`, `CollectionsModel`, `SignInFlow`, `GameSearch`); the component takes values
  and callbacks. A screen only wires the API to them; it holds no sign-in, search or saving logic
  of its own. [UI][HOIST]
- Hoist state to the lowest common ancestor that reads and writes it; keep purely visual state
  (expanded, animation) inside. Involved UI logic is a remembered plain class (`FocusMemory`),
  saved with `rememberSaveable` + `Saver` when it must survive. [HOIST]
- Composables are idempotent and side-effect free. Effects go in `LaunchedEffect` /
  `DisposableEffect`, keyed on every value they use (or `rememberUpdatedState`);
  `LaunchedEffect(Unit)` needs a comment saying why. [FX][MM]
- No backwards writes: never write state that was read earlier in the same composition. [PB]

## Performance

- Judge performance only on the R8 release build; debug Compose is several times slower. [PERF]
- No I/O, JSON decoding, sorting or filtering in a composable body: do it off Main (`Store`,
  `GameIndex`) and pass the result in, or `remember(keys)` with every input as a key. [PB][MM]
- **Never read an animated or fast-changing value in a body.** `Modifier.alpha(a)` / `scale` /
  `offset(Dp)` subscribe the composition: a recompose per frame. Read `.value` in a lambda
  modifier (`graphicsLayer { }`, `offset { }`, `drawBehind { }`) or pass `() -> T`. One
  `graphicsLayer` beats `scale().alpha()`. [PB] (Sovereign)
- **Anything that ticks on a timer gets its own flow**, collected only by what shows it, not a
  field of a screen's state. (Sovereign)
- `remember { derivedStateOf { } }` only to turn a fast-changing state into a slow one. [PB][FX]
- Every lazy `items` call has a stable server key (never an index or `hashCode`) and a
  `contentType` when kinds are mixed. Collect flows and read CompositionLocals above the list. [PB]
- A composable returning a fresh `List` stops its consumer skipping: constant sets are a top-level
  `val`. Don't annotate or wrap for stability by reflex: strong skipping compares unstable `core`
  classes by identity, so don't re-create equal instances on every emission. [STAB] (Sovereign)
- **TVs are fill-rate bound**: no background on a container its children cover, no window
  background under Compose, no placeholder drawn under a loaded image, no zero-width or
  transparent borders (`border(0.dp)` draws a hairline), no `Modifier.blur` or `RenderEffect` on
  TV paths. Size images to their box (Coil does from constraints). [OD]
- Layout traps: a `Box` in a `Column` wraps to its widest child, so centring a child needs
  `fillMaxWidth()`; `Modifier.size` is a proposal and `requiredSize` a demand. (Sovereign)

## TV focus

- Every screen sets initial focus (a remembered `FocusRequester`, requested from an effect, never
  from the body), restores it when returned to (`FocusMemory` / `focusRestorer` on lazy rows and
  grids), and gives it back when an overlay closes. [RF][FR]
- **Overlays** (drawers, strips, menus, side panels) trap focus (`focusGroup` + `focusProperties
  { onExit }`) and close on Back via `BackHandler`. Nothing behind an open overlay may have focus:
  focus that lands behind it is brought back in, as `SidePanel` does. Closing a game's panel lands
  on its card. Overlays are drawn in the activity window, never a `Dialog` window (Back was lost
  in one on a Mi TV). [FG] (judgement)
- Every focusable custom element shows its focus visibly through its `interactionSource`, not
  only by changing state in `onFocusChanged`. [FS][FOC]
- **Android TV scrolls a focused item to 30% down its list** (the platform's
  `BringIntoViewSpec`). A list that must keep showing its top uses `MinimalScroll`: every
  `SidePanel` provides it (the pivot scrolled the game panel's title out of sight), and a drawer
  or a menu's list that scrolls outside one wraps it in `ScrollsMinimally { }`. A screen that
  must stay at its top when something there takes focus scrolls after a frame
  (`withFrameNanos { }` then `animateScrollTo(0)`), or the platform's scroll lands after it.
  (judgement)
- **Never put a focus group under the dock** (a `verticalScroll` column, a `focusRestorer` row,
  a `focusGroup`). Compose's 2D search never picks a group whose left edge is left of where the
  search starts, so Right out of the dock skips it and everything in it: on Home that made the
  whole page unreachable from the dock. Left off the first of something whose nearest neighbour
  on the left is not the dock names it (`LocalDockFocus`). (judgement)

## Screens in the navigation frame

The frame is `NavFrame` (the TV's dock; a tablet's dock; a phone's tab bar). These are the
choices made for it, on purpose; change them only on purpose.

- **A screen's header sits on the wordmark's line**, after it and centred on it
  (`Modifier.onBrandLine(LocalBrandLine.current)`), never a fixed top padding under it. With no
  wordmark (a phone) it falls back to its own padding. A system page's header: the system's name
  centred in the space between the wordmark and its controls, the game count beside the controls,
  and no short-name chip (`SystemBadge`). Search's heading sits on the line too, its field under
  it.
- **A system is named by its name**, never its short-name chip, wherever a game is shown with
  its system: the hero, a game's panel, the screensaver, a card's caption ("Super
  Nintendo · 2 hours ago"). The short name stays only as the stand-in on an art tile that has no
  art.
- **Only Home draws under the dock** (`NavFrame(underNav = true)`), and only its artwork: a
  full-bleed backdrop behind the page (`HeroBackdrop`, on TV and tablet alike), moved by the
  page's scroll (`offset { }`), while the page and everything focusable start after the dock
  (`LocalNavInset`), per the focus rule above.
- **Artwork fades into the page with `Modifier.fadeOut()`** (a mask), never a gradient to
  `Sov.Surface`: the page shows the server's background, and a gradient to a flat colour leaves a
  seam over it.
- **Text over artwork is `OutlinedText`**, so it reads over any picture.
- **The TV hero is Sovereign's TV hero** (Sovereign.Android's `HeroCarousel`): a 420 dp band
  (`HERO_HEIGHT`, Sovereign's 630 of 1080) with its copy at the top: the title on one line, the
  system's full name, the byline, the description in up to four lines. No buttons and no
  short-name chip: its one control is the ticker at the bottom right, a cell per game (a cell even
  for one game, or the band has nothing to focus). Moving along it changes game, A or OK opens
  the game's details, and *Press OK for details* fades in over it while it has the focus. The
  band holds still while it has the focus or a panel is open, never wraps round (moving on by
  itself stops at the last game), sends Left off its first cell to the dock, and is entered on
  the game showing (`onEnter`), never the nearest cell. A phone's or tablet's hero keeps its
  buttons (*Details*), as Sovereign's phone hero does.
- **Details open over Home; they never take the player away.** The hero's details and every
  game card in Home's rows (Continue playing too: no panel of its own) open the game's panel on
  Home (`GamePanelHost`, with `HomeViewModel` as its `GamePanelData`); Back closes it
  onto what opened it. A system card opens its system's page.
- **A panel's D-pad reads past its last button** (`Modifier.readingScroll`): Down with no button
  left scrolls on through the description, Up scrolls back before it moves the focus, and the
  first buttons bring the title back. A list scrolled only by the focus leaves text out of reach.

## Sources

[PB] developer.android.com/develop/ui/compose/performance/bestpractices ·
[PERF] …/compose/performance · [STAB] …/compose/performance/stability ·
[OD] developer.android.com/topic/performance/rendering/overdraw ·
[MM] …/compose/mental-model · [FX] …/compose/side-effects · [HOIST] …/compose/state-hoisting ·
[UI] developer.android.com/topic/architecture/ui-layer ·
[API] github.com/androidx/androidx/blob/androidx-main/compose/docs/compose-api-guidelines.md ·
[CAPI] …/compose/docs/compose-component-api-guidelines.md ·
[KS] developer.android.com/kotlin/style-guide · [FOC] …/compose/touch-input/focus ·
[FR] …/focus/focus-restoration · [RF] …/focus/request-focus · [FS] …/focus/focused-state ·
[FG] …/focus/focus-group
