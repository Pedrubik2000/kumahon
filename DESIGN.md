---
# Machine-readable copy of this file for the mockup kit (C:\dojo\code\tools\mockup). Pairs are [dark, light].
# Change a value here AND in the text below, only on Pedro's word.
name: kumahon
colors:
  page: ["#080808", "#F5F5F5"]
  panel: ["#151515", "#FFFFFF"]
  raised: ["#1E1E1E", "#EBEBEB"]
  soft-block: ["#2A2A2A", "#E0E0E0"]
  soft-block-on-a-raised-surface: ["#3D3D3D", "#C4C4C4"]
  text: ["#FFFFFF", "#0D0D0D"]
  quiet-text: ["#A6A6A6", "#555555"]
  primary-button: ["#FFFFFF", "#0D0D0D"]
  primary-button-text: ["#080808", "#FFFFFF"]
  progress-track: ["rgba(255,255,255,.17)", "#D6D6D6"]
  toggle-off: ["rgba(255,255,255,.20)", "#C4C4C4"]
  accent: ["#9CC9FF", "#2A6AB5"]
  ice: ["#9CC9FF", "#2A6AB5"]
  copper: ["#F0A47C", "#9C4A1E"]
  jade: ["#6FD3A0", "#17704A"]
  violet: ["#C2A8FF", "#6B47C6"]
  no-colour: ["#FFFFFF", "#0D0D0D"]
typography:
  ui:
    fontFamily: "Inter"
  label-caps:
    fontFamily: "Inter"
    fontSize: 12px
    letterSpacing: "0.12em"
    textTransform: "uppercase"
rounded:
  all: "0dp"
components:
  button-primary:
    backgroundColor: "{colors.primary-button}"
    textColor: "{colors.primary-button-text}"
    height: 48px
    rounded: 0
  button-secondary:
    backgroundColor: "{colors.soft-block}"
    textColor: "{colors.text}"
    fontWeight: 700
    height: 48px
    padding: "0 18px"
    rounded: 0
  button-icon:
    backgroundColor: "transparent"
    textColor: "{colors.quiet-text}"
  chip:
    backgroundColor: "transparent"
    textColor: "{colors.quiet-text}"
    rounded: 0
  chip-selected:
    textColor: "{colors.text}"
    fontWeight: 700
    fontSize: 16px
  field:
    backgroundColor: "{colors.soft-block}"
    padding: "12px 16px"
    minHeight: 56px
    rounded: 0
  switch-track-off:
    backgroundColor: "{colors.toggle-off}"
    width: 52px
    height: 30px
    rounded: 0
  switch-track-on:
    backgroundColor: "{colors.accent}"
  popup:
    backgroundColor: "{colors.raised}"
    shadow: "0 18px 56px rgba(0,0,0,.45)"
    rounded: 0
  progress-track:
    backgroundColor: "{colors.progress-track}"
  nav-selected:
    backgroundColor: "{colors.primary-button}"
    textColor: "{colors.primary-button-text}"
---

# kumahon: the look (Pedro's pick, 2026-11-30)

Pedro picked this look himself over about twenty rounds of mockups on 2026-11-30. Every kumahon Glass screen
follows it: later mockups vary layout and behaviour only, never colours, fonts, icons or component style.
**Built on 2026-11-30** (see "Built so far"); change this file only on Pedro's word.

Reference pictures (`C:\dojo\state\oficina\files\ramon\`): `look11-all-dark.jpg`, `look11-all-light.jpg` (14 tablet
+ 15 phone screens), `look12-C.jpg` (the colour picker); per-device pictures in the device files.
**Device files** (layout, sizes, input): `DESIGN-phone.md`, `DESIGN-tablet.md`, `DESIGN-pc.md`. This file is the base for all three.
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
  row padding 18, list row 14). A selected row or source = bold name in text colour, the others quiet.
- **Dictionary popup**: raised tone, shadow `0 18px 56px rgba(0,0,0,.45)`, no line; its example block has no fill.
- **Main navigation** (rail or bottom bar, see the device files): plain icons; the selected one sits on a solid
  white / ink square.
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
Since 14:15 also: the screens' own tabs and segmented controls are bold text, the coloured "selected" frames are a
bold name or a soft block, cards on the page have no fill (`glassCard()`; `glassPanel()` is for what floats).
Marks that stay: radio and check squares, volume status marks, the tapped word's frame on the manga page, the
current volume's ring on a cover, the white frame of a rejected key.
Since 14:50 also the accent: `GlassAccent` + `glassAccent` in Glass.kt (`Glass.ice` reads it), preference
`glass_accent`, the picker (`settings/GlassLookPicker.kt`: a preview made of the app's own components, not the
mockup's mini Home), setup step 8 of 8 "Look" (the real setup has eight steps, the mockup drew six), Settings ›
Look on phone and tablet. Volume and source states keep their fixed colours (`Glass.queued`, `StatusPalette`,
"on sources" blue in Releases).
Since 15:25 also LIGHT MODE: every token in Glass.kt is a getter on `glassDark` (preference `glass_mode`: system /
dark / light; "system" = the phone's own setting, not the Classic theme). New tokens: `Glass.ink` (text on the
page), `onInk` (on the primary block), `onAccent` (on an accent fill), `onImage` and `imageScrim` (on a cover or
picture: white and dark in both modes), `iceOnImage` (the accent on a cover). No literal `Color.White` /
`Color.Black` in a Glass screen except on pictures, the drawn manga page, the bear tile and the status palette.
"Light or dark" sits above the colour picker in Settings › Look and in the setup step.
Open for Pedro: in light mode the pale ice and amber volume-status marks are faint on the light page.

## Review (his pick 2026-12-08: kumapie's "D · Word panel", in this look)

Picture and sentence (sentence normal weight, the target word bold in the accent; several contexts swipe there, the
panel stays put), and a panel (`Glass.panel`, square, no outline). Front: the small caps label "The word is hidden",
Show (primary) and Listen (soft block, plays the sentence). Back: the word big, the kana reading with its pitch line
(up to 2 patterns from the installed pitch dictionaries; none = the reading alone) and a speaker that plays the word,
then the numbered senses in the quiet text colour, then the ratings. No sentence-meaning line (manga has no
translation). Where each part sits: the device files.
**Second exception to "No red": the four rating buttons** take kumapie's rating colours so the buttons read the same
in both apps: Again `Glass.red`, Hard `#B9B5C6` dark / `#6B6678` light, Good `Glass.green`, Easy `Glass.blue`
(`#FF6B6B`, `#7CC47F`, `#6FA8FF` in dark). Text on them is `onInk`. Nothing else in Review uses these colours.
