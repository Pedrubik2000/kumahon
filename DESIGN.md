# kumahon: the look (Pedro's pick, 2026-11-30)

Pedro picked this look himself over about twenty rounds of mockups on 2026-11-30. Every kumahon Glass screen
follows it: later mockups vary layout and behaviour only, never colours, fonts, icons or component style.
**Not in the app yet**: on 2026-11-30 the app still draws the older Glass (rounded, 18 % white lines, Roboto,
Material icons). This file is the target; change it only on Pedro's word.

Reference pictures (`C:\dojo\state\oficina\files\ramon\`): `look11-all-dark.jpg`, `look11-all-light.jpg` (14 tablet
+ 15 phone screens), `look11-phone-dark.jpg`, `look11-phone-light.jpg`, `look12-C.jpg` (the colour picker).
Sources: `C:\dojo\code\plans\mockups\kumahon-whole-look\` (`python gen13.py` rebuilds the boards, `gen19.py` the
picker; the CSS of the look is `gen12.KILL + gen12.OPT['B'] + gen14.FIX['B']`, colours in `gen9.py`).

## What he decided, in his order

1. **Glass, square.** Corner radius 0 everywhere: buttons, chips, cards, covers, the popup, toggles, the logo tile.
2. **Neutral surfaces** (R = G = B). No blue or warm tint in any grey.
3. **White is the primary and selected colour in dark mode** ("I like the white"), ink in light mode.
4. **Rail and phone bar: plain icons**, a solid square block only behind the selected one.
5. **Icons: Phosphor, regular weight** (MIT).
6. **The Home hero stays as the app draws it** (`home/GlassHomePage.kt` `Backdrop`: the real banner and cover).
7. **No outlines.** No 1 px line around or between anything: buttons, chips, segments, fields, cards, rows, the
   popup, bars, toggles, covers, source boxes. His option "B · Space and type".
8. **Soft blocks** for the things that looked like plain text: secondary buttons, fields, the popup.
9. **Font: Inter.**
10. **The accent colour is the user's choice**, picked in first setup and in Settings › Look; Ice is preselected.

## Colours

| role | dark | light |
|---|---|---|
| page | `#080808` | `#F5F5F5` |
| panel (sheets, the reader's settings panel; the reader's bars at 95 %) | `#151515` | `#FFFFFF` |
| raised (the popup) | `#1E1E1E` | `#EBEBEB` |
| soft block (secondary buttons, fields, the swatch strip) | `#2A2A2A` | `#E0E0E0` |
| soft block on a raised surface (buttons inside the popup) | `#3D3D3D` | `#C4C4C4` |
| text | `#FFFFFF` | `#0D0D0D` |
| quiet text (captions, unselected chips and tabs) | `#A6A6A6` | `#555555` |
| primary button, selected rail block: fill / text | `#FFFFFF` / `#080808` | `#0D0D0D` / `#FFFFFF` |
| progress track | white 17 % | `#D6D6D6` |
| toggle when off | white 20 % | `#C4C4C4` |
| accent | user's choice, see below | |

Accent choices (dark / light). The accent is a small spice, never the fill of a big block: progress bars, the
toggle's on state, the small counts in chips, "ready to fetch" lines and other links, the highlighted word in the
reader, the Releases dots, the setup step bar.

| name | dark | light | |
|---|---|---|---|
| **Ice** | `#9CC9FF` | `#2A6AB5` | preselected |
| Copper | `#F0A47C` | `#9C4A1E` | from the bear logo tile |
| Jade | `#6FD3A0` | `#17704A` | |
| Violet | `#C2A8FF` | `#6B47C6` | |
| No colour | `#FFFFFF` | `#0D0D0D` | white / ink only |

- Accent text measured on the mockups: at least 9.8:1 on the dark page, 5.0:1 on the light page, 4.6:1 on the
  light soft block (WCAG AA is 4.5).
- **No red**, not even for Delete. Status is white / ink plus the accent.
- **The one exception: volume status colours** (`StatusPalette.kt`, three sets, his since 2026-11-25). They do not
  follow the accent and are not recoloured. The light-mode greys of those sets are neutral (`#8F8F8F`, `#5E5E5E`,
  `#555555`). Known overlap: Ice equals the "queued" blue, Copper is near the amber "failed".
- Word colours in the reader (known, new, due, mined) are untouched by this file.
- Light or dark: Follow the phone (default) / Dark / Light, in the same Look step and Settings page.

## Type

- **Inter** for Latin text (variable font, SIL OFL 1.1, rsms/inter; the mockups use
  `plans\mockups\kumahon-whole-look\fonts\inter\Inter-var.ttf`). **Its `OFL.txt` must ship with the app** (About ›
  Licences). Japanese keeps the system Japanese face.
- Sizes 12 / 14 / 16 / 22 / 32 / 40. Weights 400, 500, 700. Numbers use tabular digits.
- Section labels: 12, capitals, letter-spaced, quiet text.
- The font is bundled, so the app no longer follows the device's system font (his Samsung tablet showed a serif).

## Shape and components

Nothing has an outline and almost nothing has a fill. Things are told apart by space, size and weight.

- **Primary action** (one per screen: Resume, Continue, Mine, Show answer): solid white / ink block, height 48.
- **Secondary buttons** (On Home, Volumes, Known, Check sources, Fetch): soft block, bold text, height 48,
  padding 18. Inside the popup they take the stronger soft block.
- **Icon buttons**: bare icon in quiet text, 48 × 48 touch area, no block.
- **Chips, segmented controls, tabs**: bare text. Unselected = quiet text; selected = text colour, bold, one size
  up (16). Never wrap the selected word (`white-space: nowrap` / `maxLines = 1`). Counts in chips take the accent.
- **Fields**: soft block, padding 12 × 16, min height 56; a number value is 26 px bold with its unit as a caption.
- **Toggles**: square, 52 × 30, accent when on, grey when off.
- **Cards, lists, groups, source boxes, settings rows**: no fill, no line; rows are separated by space (settings
  row padding 18, list row 14). A selected row or source = bold name in text colour, the others quiet. The
  selected settings section in the tablet's left column = bold, 20 px.
- **Dictionary popup**: raised tone, shadow `0 18px 56px rgba(0,0,0,.45)`, no line; its example block has no fill.
- **Rail (tablet) / bottom bar (phone)**: plain icons; the selected one sits on a solid white / ink square.
- **Covers and volume tiles**: square, no shadow, no line. Volume tiles keep their status marks.
- Touch targets at least 48.

## Icons

Phosphor, regular (MIT, phosphor-icons/core; the mockups use commit `2b75f3a`, SVGs and `LICENSE` in
`plans\mockups\kumahon-whole-look\icons\phosphor`). **The licence text must ship with the app.** One set only:
no Material icons, no unicode glyphs as icons.

Three "on" states use the same icon in Phosphor's fill weight so that on and off still differ: the rated star,
the set bookmark, the dot (Ramón's reading of the rule, 2026-11-30; not shown to Pedro as a mockup).

## Built so far (2026-11-30, dark mode only)

The base is in the app: the tokens in `presentation/glass/Glass.kt` (`Glass.line` is transparent on purpose, so
every 1dp border and divider drawn with it is gone; fills use `Glass.track`), square shapes in every Glass
screen, the shared components (Pill, GlassChip, GlassToggle, rail, covers), Inter (`Glass.font`), Phosphor
(`GlassIcon.kt`, generated), both licences in About › Licences (`app/config`).
Not built: light mode, the accent setting and the Look step, the screens' own segmented controls and tabs (still a
white block when selected), the ice "selected" borders inside screens, cards without a fill.

## The colour picker ("C · Live screen")

- **First setup**: a sixth step, "Look", optional, with Skip next to Continue. Title "Pick a colour", text "Used
  for progress bars, switches and the word you look up. You can change it later in Settings › Look." It also
  asks Light or dark.
- A small real Home and a crop of a manga bubble with the highlighted word take most of the step and recolour as
  the user taps. Below them: a soft-block strip of five square swatches (48 on the phone) and the chosen colour's
  name. The chosen swatch has a check inside and a thick bar under it; no outline.
- **Settings**: a new row "Look" between Reader and Dictionaries; its page reuses the same picker under the
  Light or dark choice.

## Known gaps (as of 2026-11-30)

- Mockups only: light mode and every phone screen have never been built in the app.
- Not drawn: the reader's long-press page panel, Discover's Browse tab.
- In the mockups the phone's Releases header wraps beside "Check now", and Inter cuts the last Stats tab
  ("Sessions") at the phone's edge: fix both in layout when those screens are built.
- Not decided by him: the Releases dot for "nothing new" (drawn white / ink), whether 12 px text stays.
- The picker's "No colour" makes "ready to fetch" lines look like normal text; accepted as that option's nature.
