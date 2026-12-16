# kumahon on the PC

Extends `DESIGN.md` (colours, type, components, icons, the rules): read that first. This file holds only what is
different in the desktop app (`desktop\`, Compose Desktop, Windows MSI, versions desktop-1.0.x).

## Device and input

- Pedro's PC, a window that opens at 1280 × 800 dp; F11 or the reader's button toggles full screen.
- Mouse and keyboard. Buttons keep the 48 height, as on the tablet.

## Layout

- **Rail with labels** on the left, 200 wide, padding 16: the word "kumahon" (22 bold) on top, then text rows of
  48: Home, Library, Discover, Releases, Downloads, Review, Dictionaries, Settings (a row is hidden when its
  feature is off). The selected row is a solid white block with dark text; counts (due cards, downloads, new
  releases) sit at the right end in quiet text.
- Settings panels cap their width at 820 instead of stretching across a wide window.
- **Review**: the Show block is 420 × 72; Delete card is a button (confirm first).

## Reader

- Manga reads right to left: Left arrow / Page Down = next page, Right arrow / Page Up = previous, Home / End =
  first / last, Esc = back (or closes what is open: panel, bubble, popup), F11 = full screen, B = bookmark.
- Mouse: click the left third = next page, right third = previous; the wheel turns pages; click a word = lookup;
  Shift + move over words = lookup while hovering; right click = the whole bubble's text.
- Gear button opens the **Reader panel**, 320 wide, `panel` tone, at the side of the page: Light (brightness
  30-100, grey, invert, reset). Bookmarks show as marks on the progress line.
- Lookup is the Hachidori popup by default (turned on once per install); kumahon's own popup is the fallback.

## Review keys

Space = show the answer, 1-4 = Again / Hard / Good / Easy, Delete = delete card (asks first), Esc = cancel.

## Known gaps against DESIGN.md (open, not changed)

- The rail's background is `#0B0D12`, a blue-tinted grey (rule 2 wants neutral), and it uses literal white /
  black instead of the tokens, so it does not follow light mode or the accent.
