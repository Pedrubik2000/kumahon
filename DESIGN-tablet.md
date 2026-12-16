# kumahon on the tablet

Extends `DESIGN.md` (colours, type, components, icons, the rules): read that first. This file holds only what is
different on a tablet.

## Device and input

- Pedro's tablet: Samsung Tab S7+ (2800 × 1752 px). Touch only. He reads manga on it.
- Tablet layout = `isTabletUi()` (smallest screen width 720 dp or more); `glassDevice()` returns `"tablet"`.
  Some screens add more at larger widths: Title and the filter panel go side by side at 900 dp, setup shows
  covers at 1100 dp.
- Touch targets at least 48, as everywhere.

## Layout

- **Rail** on the left for the main navigation, no bottom bar: plain icons, the selected one on a solid white /
  ink square. Content starts right of the rail (the filter panel's padding is 108).
- **Settings**: two columns. The left column lists the sections; the selected one is bold, 20 px. The right column
  shows the section.
- **Review** (700 dp and wider): picture and sentence on the left, the panel on the right; the ratings stack inside
  the panel. Swiping between contexts moves the left side only.
- **Delete card in Review**: a pill (soft block) in the panel, then the confirm ("Delete this card?" / Keep it /
  Delete card).
- **Reader**: page taps, page turning and the seekbar are tablet controls (the PC reader does not copy them).

## Pictures

`C:\dojo\state\oficina\files\ramon\look11-all-dark.jpg`, `look11-all-light.jpg` (14 tablet + 15 phone screens).
