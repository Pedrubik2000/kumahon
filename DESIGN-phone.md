# kumahon on the phone

Extends `DESIGN.md` (colours, type, components, icons, the rules): read that first. This file holds only what is
different on a phone.

## Device and input

- Pedro's phone: Pixel 7a, about 412 × 915 dp, held upright. Touch only.
- Phone layout = `!isTabletUi()` (smallest screen width under 720 dp); `glassDevice()` returns `"phone"`.
  Screens that measure their own width switch to the phone layout under 600 dp (setup, filter panel).
- Touch targets at least 48, as everywhere.

## Layout

- **Bottom bar** for the main navigation, no rail: plain icons, the selected one on a solid white / ink square.
- One column on every screen. Side padding 16 (the filter panel's on the phone).
- **Review**: one column, top to bottom: picture, sentence, panel, ratings (Review switches to this under 700 dp).
- **Delete card in Review**: a trash icon button, then the confirm ("Delete this card?" / Keep it / Delete card).

## Pictures

`C:\dojo\state\oficina\files\ramon\look11-phone-dark.jpg`, `look11-phone-light.jpg` (15 phone screens in the look).
